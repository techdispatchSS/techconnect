import { NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  Component,
  computed,
  inject,
  input,
  output,
  signal,
  ChangeDetectionStrategy,
} from '@angular/core';

import { AuthImage } from '../../../shared/auth-image/auth-image';
import { CameraCapture, inPageCameraAvailable } from '../camera-capture/camera-capture';
import { JobDetail, JobPhoto, JobStatus, PhotoPhase } from '../../controller/controller.models';
import { JobSyncService } from '../offline/job-sync.service';
import { TechnicianApiService } from '../technician-api.service';
import { MyJob } from '../technician.models';
import { PhotoShrinker } from './photo-shrinker.service';

/** The job card needs at least one before and one after photo, and takes up to two of each. */
export const REQUIRED_PER_PHASE = 1;
export const MAX_PER_PHASE = 2;
/** Serial plates of replaced parts (#89): optional, and a few more allowed. */
export const MAX_PART_PHOTOS = 5;

const BEFORE_FROM: readonly JobStatus[] = [
  'ON_SITE',
  'WORK_STARTED',
  'ON_HOLD',
  'WORK_RESUMED',
  'COMPLETE',
];

/**
 * Before and after photos on the job card. Before photos can be taken once on site, after photos
 * once the work is complete; both stay editable until the report goes in. The camera opens inside
 * the page where the browser allows it, so the browser is never sent to the background (where a
 * phone short of memory closes the tab and the photo is lost). Otherwise, or if the camera is
 * refused, the phone's own camera app is used. Each photo is shrunk before it's sent.
 */
@Component({
  selector: 'app-job-photos',
  imports: [AuthImage, CameraCapture, NgTemplateOutlet],
  templateUrl: './job-photos.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './job-photos.scss',
})
export class JobPhotos {
  private readonly api = inject(TechnicianApiService);
  private readonly sync = inject(JobSyncService);
  private readonly shrinker = inject(PhotoShrinker);

  readonly jobId = input.required<string>();
  readonly detail = input.required<JobDetail>();
  /** The job after a photo was added or removed. */
  readonly changed = output<MyJob>();

  readonly required = REQUIRED_PER_PHASE;
  readonly max = MAX_PER_PHASE;
  readonly busy = signal<PhotoPhase | null>(null);
  readonly error = signal<string | null>(null);
  /** The phase the in-page camera is open for. */
  readonly cameraFor = signal<PhotoPhase | null>(null);
  /** Use the in-page camera, until it fails once; then the phone's camera app. */
  readonly useCamera = signal(inPageCameraAvailable());

  readonly status = computed(() => this.detail().job.status);
  readonly locked = computed(() => ['SUBMITTED', 'CLOSED'].includes(this.status()));
  readonly before = computed(() => this.of('BEFORE'));
  readonly after = computed(() => this.of('AFTER'));
  readonly partPhotos = computed(() => this.of('PART'));
  readonly maxPart = MAX_PART_PHOTOS;
  readonly canAddPart = computed(
    () => BEFORE_FROM.includes(this.status()) && this.partPhotos().length < MAX_PART_PHOTOS,
  );
  /** Shown from on site, or once there are some. */
  readonly showPart = computed(
    () => BEFORE_FROM.includes(this.status()) || this.partPhotos().length > 0,
  );
  readonly canAddBefore = computed(
    () => BEFORE_FROM.includes(this.status()) && this.before().length < MAX_PER_PHASE,
  );
  readonly canAddAfter = computed(
    () => this.status() === 'COMPLETE' && this.after().length < MAX_PER_PHASE,
  );
  /** After photos are only shown once they can be taken, or once there are some. */
  /** What the count beside a heading says: how many are still needed, or how many of the most. */
  countLabel(taken: number): string {
    return taken < REQUIRED_PER_PHASE
      ? `${REQUIRED_PER_PHASE - taken} needed`
      : `${taken} of ${MAX_PER_PHASE}`;
  }

  readonly showAfter = computed(() => this.status() === 'COMPLETE' || this.after().length > 0);

  phaseName(phase: PhotoPhase): string {
    return phase === 'BEFORE' ? 'Before' : phase === 'AFTER' ? 'After' : 'Part';
  }

  photoUrl(photo: JobPhoto): string {
    return `/v1/technician/jobs/${this.jobId()}/photos/${photo.id}`;
  }

  openCamera(phase: PhotoPhase): void {
    if (this.busy()) {
      return;
    }
    this.error.set(null);
    this.cameraFor.set(phase);
  }

  photographed(phase: PhotoPhase, photo: Blob): void {
    this.cameraFor.set(null);
    this.send(phase, photo);
  }

  cameraFailed(): void {
    this.cameraFor.set(null);
    this.useCamera.set(false);
    this.error.set(
      "The camera couldn't open inside the app. Tap the button again to use the phone's camera.",
    );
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
    this.send(phase, await this.shrinker.shrink(file));
  }

  private send(phase: PhotoPhase, photo: Blob): void {
    this.busy.set(phase);
    this.error.set(null);
    this.sync.photo(this.jobId(), phase, photo).then(
      ({ job }) => {
        this.busy.set(null);
        this.changed.emit(job);
      },
      (error: unknown) => {
        this.busy.set(null);
        this.error.set(
          this.messageOf(error) ?? "Couldn't send the photo. Check your connection and try again.",
        );
      },
    );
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
