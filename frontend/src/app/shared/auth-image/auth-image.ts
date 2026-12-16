import { HttpClient } from '@angular/common/http';
import {
  Component,
  DestroyRef,
  effect,
  inject,
  input,
  output,
  signal,
  ChangeDetectionStrategy,
} from '@angular/core';
import { DomSanitizer, SafeUrl } from '@angular/platform-browser';
import { Subscription } from 'rxjs';

/**
 * An image from an authenticated API endpoint (a job photo, a signature). A plain `<img src>`
 * can't carry the bearer token, so the bytes are fetched with it and shown from an object URL,
 * which is released when the image changes or leaves the page.
 */
@Component({
  selector: 'app-auth-image',
  template: `
    @if (url(); as src) {
      <img
        [src]="src"
        [alt]="alt()"
        [class]="imgClass()"
        [style.object-fit]="fit()"
        draggable="false"
        (load)="onLoad($event)"
      />
    } @else if (failed()) {
      <span class="auth-image-missing">Image unavailable</span>
    } @else {
      <span class="auth-image-loading" aria-hidden="true"></span>
    }
  `,
  changeDetection: ChangeDetectionStrategy.Eager,
  styles: `
    :host {
      display: block;
    }
    img {
      display: block;
      width: 100%;
      height: 100%;
      object-fit: cover;
    }
    .auth-image-loading,
    .auth-image-missing {
      display: grid;
      place-items: center;
      width: 100%;
      height: 100%;
      min-height: 4rem;
      background: var(--controller-color-divider-soft);
      color: var(--controller-color-muted);
      font-size: 0.8rem;
    }
  `,
})
export class AuthImage {
  private readonly http = inject(HttpClient);
  private readonly sanitizer = inject(DomSanitizer);

  /** API path, e.g. `/v1/controller/jobs/{id}/signature`. */
  readonly src = input.required<string>();
  readonly alt = input('');
  readonly imgClass = input('');
  /**
   * `cover` fills a thumbnail; `contain` shows the whole picture; `scale-down` shows the whole
   * picture but never stretches it past its real size, as a viewer should.
   */
  readonly fit = input<'cover' | 'contain' | 'scale-down'>('cover');
  /** The picture's real size in pixels, once it has loaded. */
  readonly loaded = output<{ width: number; height: number }>();

  readonly url = signal<SafeUrl | null>(null);
  readonly failed = signal(false);

  private objectUrl: string | null = null;
  private request: Subscription | null = null;

  constructor() {
    effect(() => this.load(this.src()));
    inject(DestroyRef).onDestroy(() => {
      this.request?.unsubscribe();
      this.release();
    });
  }

  private load(path: string): void {
    this.request?.unsubscribe();
    this.release();
    this.failed.set(false);
    this.request = this.http.get(path, { responseType: 'blob' }).subscribe({
      next: (blob) => {
        this.objectUrl = URL.createObjectURL(blob);
        this.url.set(this.sanitizer.bypassSecurityTrustUrl(this.objectUrl));
      },
      error: () => this.failed.set(true),
    });
  }

  onLoad(event: Event): void {
    const img = event.target as HTMLImageElement;
    this.loaded.emit({ width: img.naturalWidth, height: img.naturalHeight });
  }

  private release(): void {
    if (this.objectUrl) {
      URL.revokeObjectURL(this.objectUrl);
      this.objectUrl = null;
    }
    this.url.set(null);
  }
}
