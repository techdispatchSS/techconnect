import { TitleCasePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  Component,
  DestroyRef,
  computed,
  inject,
  output,
  signal,
  ChangeDetectionStrategy,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, catchError, from, interval, merge, of, startWith, switchMap } from 'rxjs';

import { priorityTone } from '../../controller/job-format';
import { RealtimeService } from '../../../core/realtime/realtime.service';
import { DeviceLocationService } from '../device-location.service';
import { TechnicianApiService } from '../technician-api.service';
import { Coordinates, DispatchAnswer, DispatchOffer } from '../technician.models';

/** New offers arrive over the socket; this beat covers it being down. */
const POLL_INTERVAL_MS = 30_000;
/** How long accepting waits for the phone's position before going without it. */
const LOCATION_WAIT_MS = 4_000;

/** "7:05" left to answer, or null once the window has passed. */
export function timeLeft(expiresAt: string, now: number): string | null {
  const seconds = Math.floor((Date.parse(expiresAt) - now) / 1000);
  if (seconds <= 0) {
    return null;
  }
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;
}

/**
 * Jobs offered to the technician that are waiting on their answer (FR-04), each with the time
 * left to answer and one tap to accept or decline. Emits `accepted` so the page around it can
 * pick up that the technician is now on a job.
 */
@Component({
  selector: 'app-dispatch-offers',
  imports: [TitleCasePipe],
  templateUrl: './dispatch-offers.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './dispatch-offers.scss',
})
export class DispatchOffers {
  private readonly api = inject(TechnicianApiService);
  private readonly realtime = inject(RealtimeService);
  private readonly location = inject(DeviceLocationService);

  /** The job an accept opened, so the page around it can take the technician there. */
  readonly accepted = output<{ readonly offer: DispatchOffer; readonly jobId: string | null }>();
  readonly priorityTone = priorityTone;

  private readonly all = signal<DispatchOffer[] | null>(null);
  private readonly now = signal(Date.now());
  readonly answering = signal<string | null>(null);
  readonly notice = signal<{ readonly kind: 'ok' | 'error'; readonly text: string } | null>(null);

  /** What can still be answered: one that lapses on screen drops off without a refetch. */
  readonly offers = computed(() =>
    (this.all() ?? []).filter((offer) => timeLeft(offer.expiresAt, this.now()) !== null),
  );
  readonly loaded = computed(() => this.all() !== null);

  constructor() {
    const destroyRef = inject(DestroyRef);
    merge(interval(POLL_INTERVAL_MS).pipe(startWith(0)), this.realtime.on('DISPATCH_CHANGED'))
      .pipe(
        switchMap(() => this.api.offers().pipe(catchError(() => of(null)))),
        takeUntilDestroyed(destroyRef),
      )
      .subscribe((offers) => {
        if (offers) {
          this.all.set(offers);
        }
      });
    interval(1000)
      .pipe(takeUntilDestroyed(destroyRef))
      .subscribe(() => this.now.set(Date.now()));
  }

  left(offer: DispatchOffer): string | null {
    return timeLeft(offer.expiresAt, this.now());
  }

  refresh(): void {
    this.api.offers().subscribe({ next: (offers) => this.all.set(offers), error: () => undefined });
  }

  accept(offer: DispatchOffer): void {
    this.answer(offer, true);
  }

  decline(offer: DispatchOffer): void {
    this.answer(offer, false);
  }

  private answer(offer: DispatchOffer, accept: boolean): void {
    if (this.answering()) {
      return;
    }
    this.answering.set(offer.dispatchId);
    this.notice.set(null);
    (accept ? this.acceptFromHere(offer) : this.api.decline(offer.dispatchId)).subscribe({
      next: (answer) => {
        this.answering.set(null);
        this.all.update((all) => (all ?? []).filter((o) => o.dispatchId !== offer.dispatchId));
        this.notice.set({
          kind: 'ok',
          text: accept
            ? `You've accepted the job at ${offer.clientName}.`
            : `Declined the job at ${offer.clientName}.`,
        });
        if (accept) {
          this.accepted.emit({ offer, jobId: answer.jobId });
        }
      },
      error: (error: unknown) => {
        this.answering.set(null);
        this.notice.set({
          kind: 'error',
          text:
            (error instanceof HttpErrorResponse &&
              (error.error as { error?: string } | null)?.error) ||
            "Couldn't send your answer. Check your connection and try again.",
        });
        // Taken, lapsed or already answered: the list is stale, so show what is really left.
        this.refresh();
      },
    });
  }

  /**
   * Shares where the technician is first, so the job records where they set off from and the
   * controller sees how far they travelled. A refused or slow fix never holds up the accept.
   */
  private acceptFromHere(offer: DispatchOffer): Observable<DispatchAnswer> {
    const fix = Promise.race([
      this.location.current().catch(() => null),
      new Promise<null>((resolve) => setTimeout(() => resolve(null), LOCATION_WAIT_MS)),
    ]);
    return from(fix).pipe(
      switchMap((at: Coordinates | null) =>
        at ? this.api.reportLocation(at).pipe(catchError(() => of(null))) : of(null),
      ),
      switchMap(() => this.api.accept(offer.dispatchId)),
    );
  }
}
