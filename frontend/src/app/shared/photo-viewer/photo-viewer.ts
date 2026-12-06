import { Component, HostListener, computed, input, model, output } from '@angular/core';

import { AuthImage } from '../auth-image/auth-image';

/** One picture in the viewer: its API path and a line saying what it is. */
export interface ViewerPhoto {
  src: string;
  caption: string;
}

/**
 * Job photos at full size, over the page: one at a time, with previous and next (buttons, or
 * the arrow keys) and Escape or the close button to go back. Pictures are fetched with the
 * user's token, as thumbnails are.
 */
@Component({
  selector: 'app-photo-viewer',
  imports: [AuthImage],
  templateUrl: './photo-viewer.html',
  styleUrl: './photo-viewer.scss',
})
export class PhotoViewer {
  readonly photos = input.required<ViewerPhoto[]>();
  /** Which photo is showing. */
  readonly index = model(0);
  readonly closed = output<void>();

  readonly current = computed(() => this.photos()[this.index()] ?? null);
  readonly hasPrevious = computed(() => this.index() > 0);
  readonly hasNext = computed(() => this.index() < this.photos().length - 1);

  previous(): void {
    if (this.hasPrevious()) {
      this.index.update((i) => i - 1);
    }
  }

  next(): void {
    if (this.hasNext()) {
      this.index.update((i) => i + 1);
    }
  }

  close(): void {
    this.closed.emit();
  }

  @HostListener('document:keydown', ['$event'])
  onKey(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
      this.close();
    } else if (event.key === 'ArrowLeft') {
      this.previous();
    } else if (event.key === 'ArrowRight') {
      this.next();
    } else {
      return;
    }
    event.preventDefault();
  }
}
