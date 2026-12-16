import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  signal,
  ChangeDetectionStrategy,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { filter, interval, merge } from 'rxjs';

import { RealtimeService } from '../../../core/realtime/realtime.service';
import { AuthImage } from '../../../shared/auth-image/auth-image';
import { PhotoViewer } from '../../../shared/photo-viewer/photo-viewer';
import { Skeleton } from '../../../shared/skeleton/skeleton';
import { ControllerApiService } from '../controller-api.service';
import {
  JOB_STATUS_LABELS,
  JobDetail,
  JobStatus,
  PRIORITY_LABELS,
  RETURN_VISIT_LABELS,
} from '../controller.models';
import { FreshdeskStatusService } from '../freshdesk-status.service';
import { JobCountsService } from '../job-counts.service';
import { PHASE_ORDER, proofPhotos } from '../proof-photos';
import {
  distanceLabel,
  elapsedLabel,
  minutesLabel,
  progressOf,
  slaCountdown,
  statusTone,
} from '../job-format';

const REFRESH_INTERVAL_MS = 10_000;

/** What the demo strip can do for the technician from each status, in the order they would. */
/** Statuses in which the technician is still working the job. */
const ACTIVE: ReadonlySet<JobStatus> = new Set<JobStatus>([
  'EN_ROUTE',
  'ON_SITE',
  'WORK_STARTED',
  'ON_HOLD',
  'WORK_RESUMED',
  'COMPLETE',
]);

const DEMO_STEPS: Partial<Record<JobStatus, { to: JobStatus; label: string }>> = {
  EN_ROUTE: { to: 'ON_SITE', label: 'Arrive on site' },
  ON_SITE: { to: 'WORK_STARTED', label: 'Start work' },
  WORK_STARTED: { to: 'COMPLETE', label: 'Finish work' },
  WORK_RESUMED: { to: 'COMPLETE', label: 'Finish work' },
  ON_HOLD: { to: 'WORK_RESUMED', label: 'Resume work' },
};

/**
 * One job, end to end (FR-05–FR-07): where it stands, who is on it, the timeline of what has
 * happened, and — once the technician has submitted their report — the form to review it and
 * close the job.
 *
 * <p>The demo strip only exists when the backend says simulation is on, and drives the same
 * service the technician app does, so a demo produces the history a real job would.
 */
@Component({
  selector: 'app-job-detail',
  imports: [AuthImage, DatePipe, PhotoViewer, ReactiveFormsModule, RouterLink, Skeleton],
  templateUrl: './job-detail.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './job-detail.scss',
})
export class JobDetailPage implements OnInit {
  private readonly api = inject(ControllerApiService);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);
  private readonly realtime = inject(RealtimeService);
  private readonly freshdesk = inject(FreshdeskStatusService);
  private readonly counts = inject(JobCountsService);
  private readonly router = inject(Router);

  private readonly jobId = this.route.snapshot.paramMap.get('jobId')!;

  readonly statusLabels = JOB_STATUS_LABELS;
  readonly returnLabels = RETURN_VISIT_LABELS;
  readonly priorityLabels = PRIORITY_LABELS;
  readonly minutesLabel = minutesLabel;
  readonly distanceLabel = distanceLabel;

  readonly detail = signal<JobDetail | null>(null);
  readonly loadFailed = signal(false);
  readonly notFound = signal(false);

  readonly closingNotes = new FormControl('', {
    nonNullable: true,
    validators: [Validators.maxLength(2000)],
  });
  readonly closing = signal(false);
  readonly closeError = signal<string | null>(null);

  readonly simulation = computed(() => this.freshdesk.status()?.simulation === true);
  readonly simBusy = signal(false);
  readonly simError = signal<string | null>(null);
  readonly holdReason = new FormControl('Waiting for site access', { nonNullable: true });

  readonly job = computed(() => this.detail()?.job ?? null);
  readonly tone = computed(() => {
    const job = this.job();
    return job ? statusTone(job.status) : 'moving';
  });
  readonly progress = computed(() => {
    const job = this.job();
    return job ? Math.round(progressOf(job.status) * 100) : 0;
  });
  readonly sla = computed(() => {
    const job = this.job();
    return job ? slaCountdown(job.slaDueAt, job.status === 'CLOSED') : null;
  });
  readonly timeOnJob = computed(() => {
    const job = this.job();
    return job ? elapsedLabel(job.acceptedAt) : '—';
  });
  readonly demoStep = computed(() => {
    const job = this.job();
    if (!job) {
      return null;
    }
    if (job.status === 'COMPLETE') {
      return { to: 'SUBMITTED' as JobStatus, label: 'Submit report' };
    }
    return DEMO_STEPS[job.status] ?? null;
  });
  readonly canHold = computed(() => {
    const status = this.job()?.status;
    return status === 'WORK_STARTED' || status === 'WORK_RESUMED';
  });
  readonly isClosed = computed(() => this.job()?.status === 'CLOSED');
  /** Taken off the technician (#93). */
  readonly isCancelled = computed(() => this.job()?.status === 'CANCELLED');
  /** Still being worked: the controller can send a note, or take the job off the technician. */
  readonly isActive = computed(() => {
    const status = this.job()?.status;
    return !!status && ACTIVE.has(status);
  });
  /** Why it was taken off the technician: the reason on its last step. */
  readonly cancelReason = computed(() => {
    const history = this.detail()?.history ?? [];
    return this.isCancelled() ? (history[history.length - 1]?.reason ?? null) : null;
  });

  readonly noteText = new FormControl('', {
    nonNullable: true,
    validators: [Validators.maxLength(500)],
  });
  readonly noteSending = signal(false);
  readonly noteSent = signal(false);
  readonly noteError = signal<string | null>(null);

  readonly withdrawReason = new FormControl('', {
    nonNullable: true,
    validators: [Validators.maxLength(500)],
  });
  readonly withdrawing = signal(false);
  readonly withdrawError = signal<string | null>(null);
  readonly photoGroups = computed(() => {
    const photos = this.detail()?.photos ?? [];
    return [
      { label: 'Before the work', photos: photos.filter((p) => p.phase === 'BEFORE') },
      { label: 'After the work', photos: photos.filter((p) => p.phase === 'AFTER') },
      { label: 'Replaced parts', photos: photos.filter((p) => p.phase === 'PART') },
    ];
  });

  /** Every photo and the signature, for the full-size viewer. */
  readonly viewerPhotos = computed(() => {
    const detail = this.detail();
    return detail ? proofPhotos(this.jobId, detail) : [];
  });
  /** Which picture the viewer shows, or null when it's closed. */
  readonly viewing = signal<number | null>(null);

  /** Opens the viewer at a photo, found by its place in the before-then-after order. */
  viewPhoto(photoId: string): void {
    const index = (this.detail()?.photos ?? [])
      .slice()
      .sort((a, b) => PHASE_ORDER[a.phase] - PHASE_ORDER[b.phase])
      .findIndex((p) => p.id === photoId);
    this.viewing.set(Math.max(0, index));
  }

  viewSignature(): void {
    this.viewing.set(this.viewerPhotos().length - 1);
  }

  photoUrl(photoId: string): string {
    return `/v1/controller/jobs/${this.jobId}/photos/${photoId}`;
  }

  signatureUrl(): string {
    return `/v1/controller/jobs/${this.jobId}/signature`;
  }

  ngOnInit(): void {
    this.load();
    merge(
      interval(REFRESH_INTERVAL_MS),
      this.realtime.on('JOB_CHANGED').pipe(filter((event) => event.jobId === this.jobId)),
    )
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => {
        // A closed job will not change; and a form being filled in must not be reset under the
        // controller, which a quiet refresh of the same values does not do.
        if (!this.isClosed() && !this.isCancelled()) {
          this.load();
        }
      });
  }

  close(): void {
    const detail = this.detail();
    if (!detail || !detail.canClose || this.closing() || this.closingNotes.invalid) {
      return;
    }
    this.closing.set(true);
    this.closeError.set(null);
    this.api.closeJob(this.jobId, this.closingNotes.value.trim() || null).subscribe({
      next: (updated) => {
        this.closing.set(false);
        this.detail.set(updated);
        this.counts.refresh();
      },
      error: (error: unknown) => {
        this.closing.set(false);
        this.closeError.set(serverMessage(error) ?? "Couldn't close this job. Try again.");
        this.load();
      },
    });
  }

  /** Sends the technician on the job a short note, to their phone and their alerts (#93). */
  sendNote(): void {
    const message = this.noteText.value.trim();
    if (this.noteSending() || this.noteText.invalid) {
      return;
    }
    if (!message) {
      this.noteError.set('Write the note first.');
      return;
    }
    this.noteSending.set(true);
    this.noteError.set(null);
    this.noteSent.set(false);
    this.api.sendTechnicianNote(this.jobId, message).subscribe({
      next: () => {
        this.noteSending.set(false);
        this.noteSent.set(true);
        this.noteText.reset();
      },
      error: (error: unknown) => {
        this.noteSending.set(false);
        this.noteError.set(serverMessage(error) ?? "Couldn't send the note. Try again.");
      },
    });
  }

  /**
   * Takes the job off the technician (#93). To send it to someone else, the dispatch form opens
   * straight after; otherwise the incident is back in the queue.
   */
  withdraw(reassign: boolean): void {
    const reason = this.withdrawReason.value.trim();
    if (this.withdrawing() || this.withdrawReason.invalid) {
      return;
    }
    if (!reason) {
      this.withdrawError.set('Say why the job is being taken off the technician.');
      return;
    }
    this.withdrawing.set(true);
    this.withdrawError.set(null);
    this.api.withdrawJob(this.jobId, reason, reassign).subscribe({
      next: (updated) => {
        this.withdrawing.set(false);
        this.detail.set(updated);
        this.counts.refresh();
        if (reassign) {
          void this.router.navigate(['/incidents', 'dispatch', updated.job.incidentId]);
        }
      },
      error: (error: unknown) => {
        this.withdrawing.set(false);
        this.withdrawError.set(
          serverMessage(error) ?? "Couldn't take the job off the technician. Try again.",
        );
        this.load();
      },
    });
  }

  /** Demo: the technician takes their next step. */
  advance(): void {
    const step = this.demoStep();
    if (!step || this.simBusy()) {
      return;
    }
    this.simBusy.set(true);
    this.simError.set(null);
    const call =
      step.to === 'SUBMITTED'
        ? this.api.simulateJobReport(this.jobId)
        : this.api.simulateJobStatus(this.jobId, step.to, null);
    this.afterSimulation(call);
  }

  /** Demo: the technician puts the job on hold, with a reason the controller will see. */
  hold(): void {
    if (this.simBusy()) {
      return;
    }
    this.simBusy.set(true);
    this.simError.set(null);
    this.afterSimulation(
      this.api.simulateJobStatus(this.jobId, 'ON_HOLD', this.holdReason.value.trim() || null),
    );
  }

  private afterSimulation(call: ReturnType<ControllerApiService['simulateJobReport']>): void {
    call.subscribe({
      next: (updated) => {
        this.simBusy.set(false);
        this.detail.set(updated);
        this.counts.refresh();
      },
      error: (error: unknown) => {
        this.simBusy.set(false);
        this.simError.set(serverMessage(error) ?? "The demo step didn't go through.");
      },
    });
  }

  private load(): void {
    this.api.getJob(this.jobId).subscribe({
      next: (detail) => {
        this.detail.set(detail);
        this.loadFailed.set(false);
        this.notFound.set(false);
      },
      error: (error: unknown) => {
        if (error instanceof HttpErrorResponse && error.status === 404) {
          this.notFound.set(true);
        } else if (!this.detail()) {
          this.loadFailed.set(true);
        }
      },
    });
  }
}

function serverMessage(error: unknown): string | null {
  return error instanceof HttpErrorResponse
    ? ((error.error as { error?: string } | null)?.error ?? null)
    : null;
}
