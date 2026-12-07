import { HttpErrorResponse } from '@angular/common/http';
import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';
import { Observable, Subject, firstValueFrom } from 'rxjs';

import { JobStatus, JobSummary, PhotoPhase } from '../../controller/controller.models';
import { TechnicianApiService, isUnreachable } from '../technician-api.service';
import { Coordinates, JobReport, MyJob } from '../technician.models';
import { OfflineCache } from './offline-cache';
import { OUTBOX_STORE, OutboxItem } from './outbox-store';
import { summaryWithPending, withPending } from './pending-view';

/** What came of an action: done on the server, or saved on the phone to send later. */
export interface SyncResult {
  readonly job: MyJob;
  readonly saved: boolean;
}

/**
 * Keeps a technician working without signal (#88). Steps, photos and the report go straight to
 * the server when they can. When the phone can't reach it, or earlier actions on the same job are
 * still waiting, they are saved on the phone and sent in order once it can, each with a key so a
 * retry is never done twice. The app shows the job as it will be once they arrive.
 *
 * <p>If the server turns a saved action down (the controller closed the job meanwhile, say), it
 * and whatever was saved after it for that job are dropped, and the job says why.
 */
@Injectable({ providedIn: 'root' })
export class JobSyncService {
  private readonly api = inject(TechnicianApiService);
  private readonly cache = inject(OfflineCache);
  private readonly store = inject(OUTBOX_STORE);

  /** How often to try again while something is waiting. */
  static readonly RETRY_MS = 30_000;

  private readonly items = signal<readonly OutboxItem[]>([]);
  private readonly urls = new Map<string, string>();
  private flushing: Promise<void> | null = null;
  private timer: ReturnType<typeof setInterval> | null = null;

  /** Everything saved on the phone and not sent yet, oldest first. */
  readonly pending = this.items.asReadonly();
  readonly pendingCount = computed(() => this.items().length);
  readonly online = signal(typeof navigator === 'undefined' ? true : navigator.onLine);
  /** Per job: why a saved action was turned down when it was finally sent. */
  readonly problems = signal<Readonly<Record<string, string>>>({});
  /** A job whose saved actions have all reached the server: screens showing it should reload. */
  readonly sent = new Subject<string>();

  private readonly ready: Promise<void>;

  constructor() {
    this.ready = this.store
      .all()
      .then((saved) => this.items.set(saved))
      .catch(() => undefined);
    if (typeof window !== 'undefined') {
      const online = () => {
        this.online.set(true);
        void this.flush();
      };
      const offline = () => this.online.set(false);
      window.addEventListener('online', online);
      window.addEventListener('offline', offline);
      inject(DestroyRef).onDestroy(() => {
        window.removeEventListener('online', online);
        window.removeEventListener('offline', offline);
        this.stopTimer();
      });
    }
    void this.ready.then(() => this.flush());
  }

  pendingFor(jobId: string): number {
    return this.items().filter((item) => item.jobId === jobId).length;
  }

  /** The job as it will be once the phone's saved actions for it are sent. */
  view(job: MyJob): MyJob {
    return withPending(job, this.items(), (key, photo) => this.urlFor(key, photo));
  }

  summary(job: JobSummary): JobSummary {
    return summaryWithPending(job, this.items());
  }

  dismissProblem(jobId: string): void {
    const rest = { ...this.problems() };
    delete rest[jobId];
    this.problems.set(rest);
  }

  step(
    jobId: string,
    status: JobStatus,
    reason: string | null,
    at: Coordinates | null,
  ): Promise<SyncResult> {
    return this.act({ ...this.base(jobId), kind: 'status', status, reason, at }, (item) =>
      this.api.updateJobStatus(jobId, status, reason ?? undefined, at, {
        key: item.key,
        occurredAt: item.createdAt,
      }),
    );
  }

  photo(jobId: string, phase: PhotoPhase, photo: Blob): Promise<SyncResult> {
    return this.act({ ...this.base(jobId), kind: 'photo', phase, photo }, (item) =>
      this.api.addPhoto(jobId, phase, photo, item.key),
    );
  }

  report(jobId: string, report: JobReport): Promise<SyncResult> {
    return this.act({ ...this.base(jobId), kind: 'report', report }, (item) =>
      this.api.submitReport(jobId, report, item.key),
    );
  }

  /** Sends what is waiting, oldest first. Stops at the first sign the server is still out of reach. */
  flush(): Promise<void> {
    this.flushing ??= this.sendAll().finally(() => {
      this.flushing = null;
      this.syncTimer();
    });
    return this.flushing;
  }

  /** On sign-out: what is saved is the signed-in technician's and goes with them. */
  async clear(): Promise<void> {
    this.items.set([]);
    this.problems.set({});
    this.urls.forEach((url) => URL.revokeObjectURL?.(url));
    this.urls.clear();
    this.stopTimer();
    this.cache.clear();
    await this.store.clear().catch(() => undefined);
  }

  /**
   * Straight to the server when nothing for this job is waiting; saved for later when the phone
   * can't reach it. Any other failure is the caller's to show, as before.
   */
  private async act(
    item: OutboxItem,
    send: (item: OutboxItem) => Observable<MyJob>,
  ): Promise<SyncResult> {
    await this.ready;
    if (this.pendingFor(item.jobId) === 0) {
      try {
        const job = await firstValueFrom(send(item));
        return { job, saved: false };
      } catch (error: unknown) {
        if (!isUnreachable(error)) {
          throw error;
        }
        this.online.set(false);
      }
    }
    const known = this.api.lastSeen(item.jobId);
    if (!known) {
      // This phone has never had the job, so there is nothing to show the change on: leave it
      // to the caller to say there is no connection, rather than keep it out of sight.
      throw new HttpErrorResponse({ status: 0, statusText: 'No connection' });
    }
    await this.save(item);
    return { job: this.view(known), saved: true };
  }

  private async save(item: OutboxItem): Promise<void> {
    this.items.update((items) => [...items, item]);
    await this.store.add(item).catch(() => undefined);
    this.syncTimer();
  }

  private async sendAll(): Promise<void> {
    await this.ready;
    while (this.items().length > 0) {
      const item = this.items()[0];
      try {
        await firstValueFrom(this.sendSaved(item));
        await this.forget(item);
        this.online.set(true);
        if (this.pendingFor(item.jobId) === 0) {
          this.sent.next(item.jobId);
        }
      } catch (error: unknown) {
        if (isUnreachable(error) || (error instanceof HttpErrorResponse && error.status >= 500)) {
          if (isUnreachable(error)) {
            this.online.set(false);
          }
          return; // Try again later, in the same order.
        }
        await this.dropJob(item, error);
      }
    }
  }

  private sendSaved(item: OutboxItem): Observable<MyJob> {
    switch (item.kind) {
      case 'status':
        return this.api.updateJobStatus(
          item.jobId,
          item.status,
          item.reason ?? undefined,
          item.at,
          { key: item.key, occurredAt: item.createdAt },
        );
      case 'photo':
        return this.api.addPhoto(item.jobId, item.phase, item.photo, item.key);
      case 'report':
        return this.api.submitReport(item.jobId, item.report, item.key);
    }
  }

  /** Turned down: drop it and what came after it for the job, which depended on it. */
  private async dropJob(item: OutboxItem, error: unknown): Promise<void> {
    const reason =
      (error instanceof HttpErrorResponse && (error.error as { error?: string } | null)?.error) ||
      'The server turned it down.';
    const dropped = this.items().filter((saved) => saved.jobId === item.jobId);
    for (const saved of dropped) {
      await this.forget(saved);
    }
    this.problems.update((problems) => ({
      ...problems,
      [item.jobId]: `${dropped.length === 1 ? 'A change' : `${dropped.length} changes`} saved on this phone couldn't be sent: ${reason}`,
    }));
    this.sent.next(item.jobId);
  }

  private async forget(item: OutboxItem): Promise<void> {
    this.items.update((items) => items.filter((saved) => saved.key !== item.key));
    const url = this.urls.get(item.key);
    if (url) {
      URL.revokeObjectURL?.(url);
      this.urls.delete(item.key);
    }
    await this.store.remove(item.key).catch(() => undefined);
  }

  private base(jobId: string) {
    return { key: newKey(), jobId, createdAt: new Date().toISOString() };
  }

  private urlFor(key: string, photo: Blob): string {
    let url = this.urls.get(key);
    if (!url) {
      url = typeof URL.createObjectURL === 'function' ? URL.createObjectURL(photo) : '';
      this.urls.set(key, url);
    }
    return url;
  }

  private syncTimer(): void {
    if (this.items().length > 0 && !this.timer) {
      this.timer = setInterval(() => void this.flush(), JobSyncService.RETRY_MS);
    } else if (this.items().length === 0) {
      this.stopTimer();
    }
  }

  private stopTimer(): void {
    if (this.timer) {
      clearInterval(this.timer);
      this.timer = null;
    }
  }
}

function newKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 12)}`;
}
