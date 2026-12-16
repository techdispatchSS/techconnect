import { Component, computed, inject, signal, ChangeDetectionStrategy } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';

import { RealtimeService } from '../../../core/realtime/realtime.service';
import { JOB_STATUS_LABELS, JobSummary } from '../../controller/controller.models';
import { statusTone } from '../../controller/job-format';
import { IN_HAND } from '../job-steps';
import { JobSyncService } from '../offline/job-sync.service';
import { TechnicianApiService } from '../technician-api.service';

/**
 * The technician's jobs in hand on their home page, each opening the job screen. Finished jobs
 * have their own Past jobs screen in the sidebar.
 */
@Component({
  selector: 'app-my-jobs',
  imports: [RouterLink],
  templateUrl: './my-jobs.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './my-jobs.scss',
})
export class MyJobs {
  private readonly api = inject(TechnicianApiService);
  readonly sync = inject(JobSyncService);

  readonly labels = JOB_STATUS_LABELS;
  readonly statusTone = statusTone;
  private readonly all = signal<JobSummary[] | null>(null);
  readonly loadFailed = signal(false);

  /** At the status each will have once what is saved on the phone is sent (#88). */
  readonly inHand = computed(() =>
    (this.all() ?? [])
      .map((job) => this.sync.summary(job))
      .filter((job) => IN_HAND.has(job.status)),
  );
  readonly loaded = computed(() => this.all() !== null);

  constructor() {
    this.reload();
    inject(RealtimeService)
      .on('JOB_CHANGED')
      .pipe(takeUntilDestroyed())
      .subscribe(() => this.reload());
    this.sync.sent.pipe(takeUntilDestroyed()).subscribe(() => this.reload());
  }

  reload(): void {
    this.loadFailed.set(false);
    this.api.myJobs().subscribe({
      next: (jobs) => this.all.set(jobs),
      error: () => this.loadFailed.set(true),
    });
  }
}
