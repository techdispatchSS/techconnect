import {
  Component,
  ElementRef,
  HostListener,
  afterNextRender,
  computed,
  inject,
  Injector,
  input,
  model,
  output,
  signal,
  viewChild,
  ChangeDetectionStrategy,
} from '@angular/core';

import { AuthImage } from '../auth-image/auth-image';

/** One picture in the viewer: its API path and a line saying what it is. */
export interface ViewerPhoto {
  src: string;
  caption: string;
}

/** Zoom steps, as a share of the picture's real size. */
const ZOOM_STEPS = [0.1, 0.25, 0.5, 0.75, 1, 1.5, 2, 3, 4];
const MAX_ZOOM = ZOOM_STEPS[ZOOM_STEPS.length - 1];
/** Room kept around a fitted picture, in pixels. */
const STAGE_MARGIN = 24;
/** A press that moves less than this is a click, not a drag. */
const DRAG_THRESHOLD = 4;

/**
 * Job photos in a panel over the page. A picture starts fitted to the panel and is never
 * stretched past its real size. Zoom with the buttons, the + and - keys, or by clicking the
 * picture; drag to look around a zoomed picture. Previous and next (buttons, arrow keys or the
 * thumbnails) move between pictures, and Escape, the close button or the backdrop closes it.
 * Pictures are fetched with the user's token, as thumbnails are.
 */
@Component({
  selector: 'app-photo-viewer',
  imports: [AuthImage],
  templateUrl: './photo-viewer.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './photo-viewer.scss',
})
export class PhotoViewer {
  private readonly injector = inject(Injector);

  readonly photos = input.required<ViewerPhoto[]>();
  /** Which photo is showing. */
  readonly index = model(0);
  readonly closed = output<void>();

  readonly current = computed<ViewerPhoto | null>(() => this.photos()[this.index()] ?? null);
  readonly hasPrevious = computed(() => this.index() > 0);
  readonly hasNext = computed(() => this.index() < this.photos().length - 1);

  /** The current picture's real size, once loaded. */
  readonly natural = signal<{ width: number; height: number } | null>(null);
  /** The zoom that fits the picture in the panel (at most 1: real size). */
  readonly fitScale = signal(1);
  /** The chosen zoom, or null when the picture is fitted to the panel. */
  readonly zoom = signal<number | null>(null);

  readonly scale = computed(() => this.zoom() ?? this.fitScale());
  readonly zoomed = computed(() => this.zoom() !== null);
  readonly zoomLabel = computed(() => `${Math.round(this.scale() * 100)}%`);
  readonly canZoomIn = computed(() => this.natural() !== null && this.scale() < MAX_ZOOM);
  readonly canZoomOut = computed(() => this.zoomed());
  /** The picture's size on screen while zoomed. */
  readonly zoomedSize = computed(() => {
    const natural = this.natural();
    const zoom = this.zoom();
    return natural && zoom !== null
      ? { width: Math.round(natural.width * zoom), height: Math.round(natural.height * zoom) }
      : null;
  });

  private readonly stage = viewChild<ElementRef<HTMLElement>>('stage');
  private drag: {
    x: number;
    y: number;
    left: number;
    top: number;
    moved: boolean;
    onPicture: boolean;
  } | null = null;

  show(index: number): void {
    if (index < 0 || index >= this.photos().length || index === this.index()) {
      return;
    }
    this.index.set(index);
    this.natural.set(null);
    this.zoom.set(null);
  }

  previous(): void {
    this.show(this.index() - 1);
  }

  next(): void {
    this.show(this.index() + 1);
  }

  close(): void {
    this.closed.emit();
  }

  onLoaded(size: { width: number; height: number }): void {
    this.natural.set(size);
    this.measure();
  }

  zoomIn(): void {
    if (!this.canZoomIn()) {
      return;
    }
    const now = this.scale();
    this.setZoom(ZOOM_STEPS.find((step) => step > now + 0.001) ?? MAX_ZOOM);
  }

  zoomOut(): void {
    if (!this.zoomed()) {
      return;
    }
    const now = this.scale();
    const smaller = [...ZOOM_STEPS].reverse().find((step) => step < now - 0.001);
    this.setZoom(smaller === undefined || smaller <= this.fitScale() ? null : smaller);
  }

  /** Back to the whole picture in the panel. */
  fit(): void {
    this.zoom.set(null);
  }

  /** One screen pixel per picture pixel. */
  actualSize(): void {
    if (this.natural()) {
      this.setZoom(1);
    }
  }

  onPointerDown(event: PointerEvent): void {
    const stage = this.stage()?.nativeElement;
    if (!stage || event.button !== 0) {
      return;
    }
    this.drag = {
      x: event.clientX,
      y: event.clientY,
      left: stage.scrollLeft,
      top: stage.scrollTop,
      moved: false,
      onPicture: (event.target as Element).closest('.pv-image') !== null,
    };
    if (this.zoomed()) {
      stage.setPointerCapture?.(event.pointerId);
    }
  }

  onPointerMove(event: PointerEvent): void {
    const stage = this.stage()?.nativeElement;
    if (!this.drag || !stage) {
      return;
    }
    const dx = event.clientX - this.drag.x;
    const dy = event.clientY - this.drag.y;
    if (Math.abs(dx) + Math.abs(dy) > DRAG_THRESHOLD) {
      this.drag.moved = true;
    }
    if (this.zoomed() && this.drag.moved) {
      stage.scrollLeft = this.drag.left - dx;
      stage.scrollTop = this.drag.top - dy;
    }
  }

  /** A click on the picture zooms in on that spot, or back out to fit. */
  onPointerUp(event: PointerEvent): void {
    const drag = this.drag;
    this.drag = null;
    if (!drag || drag.moved || !drag.onPicture || !this.natural()) {
      return;
    }
    if (this.zoomed()) {
      this.fit();
      return;
    }
    const picture = (event.target as Element).closest('.pv-image')?.getBoundingClientRect();
    const fit = this.fitScale();
    const focus = picture ? this.spotOnPicture(event, picture) : { x: 0.5, y: 0.5 };
    this.setZoom(fit < 0.5 ? 1 : Math.min(MAX_ZOOM, fit * 2), focus);
  }

  @HostListener('window:resize')
  measure(): void {
    const stage = this.stage()?.nativeElement;
    const natural = this.natural();
    if (!stage || !natural || natural.width === 0 || natural.height === 0) {
      return;
    }
    const width = Math.max(stage.clientWidth - STAGE_MARGIN * 2, 1);
    const height = Math.max(stage.clientHeight - STAGE_MARGIN * 2, 1);
    this.fitScale.set(Math.min(1, width / natural.width, height / natural.height));
  }

  @HostListener('document:keydown', ['$event'])
  onKey(event: KeyboardEvent): void {
    switch (event.key) {
      case 'Escape':
        this.close();
        break;
      case 'ArrowLeft':
        this.previous();
        break;
      case 'ArrowRight':
        this.next();
        break;
      case '+':
      case '=':
        this.zoomIn();
        break;
      case '-':
        this.zoomOut();
        break;
      case '0':
        this.fit();
        break;
      default:
        return;
    }
    event.preventDefault();
  }

  /** Where on the shown picture a click fell, from 0 to 1 each way. */
  private spotOnPicture(event: PointerEvent, box: DOMRect): { x: number; y: number } {
    const natural = this.natural()!;
    const shownWidth = natural.width * this.fitScale();
    const shownHeight = natural.height * this.fitScale();
    const left = box.left + (box.width - shownWidth) / 2;
    const top = box.top + (box.height - shownHeight) / 2;
    const clamp = (n: number) => Math.min(1, Math.max(0, n));
    return {
      x: clamp((event.clientX - left) / shownWidth),
      y: clamp((event.clientY - top) / shownHeight),
    };
  }

  /** Sets the zoom and keeps a spot of the picture (default: the middle) in view. */
  private setZoom(zoom: number | null, focus = { x: 0.5, y: 0.5 }): void {
    this.measure();
    this.zoom.set(zoom !== null && zoom <= this.fitScale() ? null : zoom);
    afterNextRender(
      () => {
        const stage = this.stage()?.nativeElement;
        const size = this.zoomedSize();
        if (!stage || !size) {
          return;
        }
        stage.scrollLeft = size.width * focus.x - stage.clientWidth / 2 + STAGE_MARGIN;
        stage.scrollTop = size.height * focus.y - stage.clientHeight / 2 + STAGE_MARGIN;
      },
      { injector: this.injector },
    );
  }
}
