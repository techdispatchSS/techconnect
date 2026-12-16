import {
  AfterViewInit,
  Component,
  ElementRef,
  OnDestroy,
  input,
  output,
  signal,
  viewChild,
  ChangeDetectionStrategy,
} from '@angular/core';

/** Longest edge kept: plenty to see a fault or a finished install, a fraction of the upload. */
export const MAX_EDGE = 1600;
const QUALITY = 0.85;

/** Whether this browser can show the camera inside the page. */
export function inPageCameraAvailable(): boolean {
  return typeof navigator !== 'undefined' && !!navigator.mediaDevices?.getUserMedia;
}

/**
 * The phone's back camera, shown inside the page. Taking a photo this way keeps the browser in
 * front: opening the phone's own camera app sends the browser to the background, where Android
 * may close the tab to free memory and the photo is lost ("unable to complete previous operation
 * due to low memory"). The frame is captured straight at {@link MAX_EDGE} as a JPEG, so nothing
 * the size of a full camera photo is ever held in memory.
 */
@Component({
  selector: 'app-camera-capture',
  templateUrl: './camera-capture.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './camera-capture.scss',
})
export class CameraCapture implements AfterViewInit, OnDestroy {
  private readonly video = viewChild.required<ElementRef<HTMLVideoElement>>('video');

  /** What the photo is of, for the heading. */
  readonly label = input('Photo');

  /** The photo, as a JPEG. */
  readonly taken = output<Blob>();
  /** Closed without a photo. */
  readonly cancelled = output<void>();
  /** The camera couldn't be opened (refused, missing or in use): use the file picker instead. */
  readonly unavailable = output<void>();

  readonly ready = signal(false);
  readonly capturing = signal(false);

  private stream: MediaStream | null = null;
  private closed = false;

  async ngAfterViewInit(): Promise<void> {
    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        video: {
          facingMode: { ideal: 'environment' },
          width: { ideal: 1920 },
          height: { ideal: 1080 },
        },
        audio: false,
      });
      if (this.closed) {
        stop(stream);
        return;
      }
      this.stream = stream;
      const video = this.video().nativeElement;
      video.srcObject = stream;
      await video.play().catch(() => undefined);
      this.ready.set(true);
    } catch {
      if (!this.closed) {
        this.unavailable.emit();
      }
    }
  }

  ngOnDestroy(): void {
    this.closed = true;
    this.release();
  }

  async capture(): Promise<void> {
    const video = this.video().nativeElement;
    if (!this.ready() || this.capturing() || !video.videoWidth || !video.videoHeight) {
      return;
    }
    this.capturing.set(true);
    const scale = Math.min(1, MAX_EDGE / Math.max(video.videoWidth, video.videoHeight));
    const canvas = document.createElement('canvas');
    canvas.width = Math.round(video.videoWidth * scale);
    canvas.height = Math.round(video.videoHeight * scale);
    const context = canvas.getContext('2d');
    if (!context) {
      this.capturing.set(false);
      this.unavailable.emit();
      return;
    }
    context.drawImage(video, 0, 0, canvas.width, canvas.height);
    const blob = await new Promise<Blob | null>((resolve) =>
      canvas.toBlob(resolve, 'image/jpeg', QUALITY),
    );
    this.capturing.set(false);
    if (!blob) {
      this.unavailable.emit();
      return;
    }
    this.release();
    this.taken.emit(blob);
  }

  cancel(): void {
    this.release();
    this.cancelled.emit();
  }

  private release(): void {
    if (this.stream) {
      stop(this.stream);
      this.stream = null;
    }
    this.ready.set(false);
  }
}

function stop(stream: MediaStream): void {
  stream.getTracks().forEach((track) => track.stop());
}
