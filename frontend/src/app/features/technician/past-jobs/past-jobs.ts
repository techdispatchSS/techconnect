import { DatePipe } from '@angular/common';
import { Component, computed, inject, signal, ChangeDetectionStrategy } from '@angular/core';
import { RouterLink } from '@angular/router';

import { JOB_STATUS_LABELS, JobSummary } from '../../controller/controller.models';
import { TechnicianApiService } from '../technician-api.service';

const PAGE_SIZE = 20;

/**
 * The technician's finished jobs, reached from the sidebar so the home screen stays about the
 * work in hand. Newest first, twenty at a time, each opening the job card as it was submitted.
 */
@Component({
  selector: 'app-past-jobs',
  imports: [DatePipe, RouterLink],
  templateUrl: './past-jobs.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './past-jobs.scss',
})
export class PastJobs {
  private readonly api = inject(TechnicianApiService);

  readonly labels = JOB_STATUS_LABELS;
  readonly jobs = signal<JobSummary[]>([]);
  readonly total = signal(0);
  readonly loaded = signal(false);
  readonly loading = signal(false);
  readonly loadFailed = signal(false);
  readonly hasMore = computed(() => this.jobs().length < this.total());

  private page = 0;

  constructor() {
    this.load();
  }

  load(): void {
    if (this.loading()) {
      return;
    }
    this.loading.set(true);
    this.loadFailed.set(false);
    this.api.pastJobs(this.page, PAGE_SIZE).subscribe({
      next: (result) => {
        this.jobs.update((shown) => [...shown, ...result.content]);
        this.total.set(result.totalElements);
        this.page += 1;
        this.loading.set(false);
        this.loaded.set(true);
      },
      error: () => {
        this.loading.set(false);
        this.loadFailed.set(true);
      },
    });
  }

  /** When the job ended, from the technician's side: when they sent the report. */
  finishedAt(job: JobSummary): string {
    return job.closedAt ?? job.submittedAt ?? job.acceptedAt;
  }
}
