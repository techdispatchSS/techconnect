import { NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, input, output, signal } from '@angular/core';

import { AuthImage } from '../../../shared/auth-image/auth-image';
import { JobDetail, JobPhoto, JobStatus, PhotoPhase } from '../../controller/controller.models';
import { TechnicianApiService } from '../technician-api.service';
import { MyJob } from '../technician.models';
import { PhotoShrinker } from './photo-shrinker.service';

/** The job card asks for two of each; up to four allows a better angle. */
export const REQUIRED_PER_PHASE = 2;
export const MAX_PER_PHASE = 4;

const BEFORE_FROM: readonly JobStatus[] = [
  'ON_SITE',
  'WORK_STARTED',
  'ON_HOLD',
  'WORK_RESUMED',
  'COMPLETE',
];

/**
 * Before and after photos on the job card. Before photos can be taken once on site, after photos
 * once the work is complete; both stay editable until the report goes in. The phone's camera
 * opens straight away, and each photo is shrunk before it's sent.
 */
@Component({
  selector: 'app-job-photos',
  imports: [AuthImage, NgTemplateOutlet],
  templateUrl: './job-photos.html',
  styleUrl: './job-photos.scss',
})
export class JobPhotos {
  private readonly api = inject(TechnicianApiService);
  private readonly shrinker = inject(PhotoShrinker);

  readonly jobId = input.required<string>();
  readonly detail = input.required<JobDetail>();
  /** The job after a photo was added or removed. */
  readonly changed = output<MyJob>();

  readonly required = REQUIRED_PER_PHASE;
  readonly max = MAX_PER_PHASE;
  readonly busy = signal<PhotoPhase | null>(null);
  readonly error = signal<string | null>(null);

  readonly status = computed(() => this.detail().job.status);
  readonly locked = computed(() => ['SUBMITTED', 'CLOSED'].includes(this.status()));
  readonly before = computed(() => this.of('BEFORE'));
  readonly after = computed(() => this.of('AFTER'));
  readonly canAddBefore = computed(
    () => BEFORE_FROM.includes(this.status()) && this.before().length < MAX_PER_PHASE,
  );
  readonly canAddAfter = computed(
    () => this.status() === 'COMPLETE' && this.after().length < MAX_PER_PHASE,
  );
  /** After photos are only shown once they can be taken, or once there are some. */
  readonly showAfter = computed(() => this.status() === 'COMPLETE' || this.after().length > 0);

  photoUrl(photo: JobPhoto): string {
    return `/v1/technician/jobs/${this.jobId()}/photos/${photo.id}`;
  }

  async chosen(phase: PhotoPhase, event: Event): Promise<void> {
    const field = event.target as HTMLInputElement;
    const file = field.files?.[0];
    field.value = '';
    if (!file || this.busy()) {
      return;
    }
    this.busy.set(phase);
    this.error.set(null);
    const photo = await this.shrinker.shrink(file);
    this.api.addPhoto(this.jobId(), phase, photo).subscribe({
      next: (job) => {
        this.busy.set(null);
        this.changed.emit(job);
      },
      error: (error: unknown) => {
        this.busy.set(null);
        this.error.set(
          this.messageOf(error) ?? "Couldn't send the photo. Check your connection and try again.",
        );
      },
    });
  }

  remove(photo: JobPhoto): void {
    if (this.busy()) {
      return;
    }
    this.busy.set(photo.phase);
    this.error.set(null);
    this.api.removePhoto(this.jobId(), photo.id).subscribe({
      next: (job) => {
        this.busy.set(null);
        this.changed.emit(job);
      },
      error: (error: unknown) => {
        this.busy.set(null);
        this.error.set(this.messageOf(error) ?? "Couldn't remove the photo. Try again.");
      },
    });
  }

  private of(phase: PhotoPhase): JobPhoto[] {
    return (this.detail().photos ?? []).filter((p) => p.phase === phase);
  }

  private messageOf(error: unknown): string | null {
    return (
      (error instanceof HttpErrorResponse && (error.error as { error?: string } | null)?.error) ||
      null
    );
  }
}
