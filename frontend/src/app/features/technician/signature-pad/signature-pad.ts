import {
  AfterViewInit,
  Component,
  ElementRef,
  computed,
  output,
  signal,
  viewChild,
  ChangeDetectionStrategy,
} from '@angular/core';

/**
 * A box the customer signs in with their finger (or a mouse). Emits the drawing as a PNG data
 * URL after each stroke, and null when cleared. The canvas is sized to the box at the screen's
 * pixel density so the line stays crisp on a phone.
 */
@Component({
  selector: 'app-signature-pad',
  templateUrl: './signature-pad.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './signature-pad.scss',
})
export class SignaturePad implements AfterViewInit {
  private readonly canvas = viewChild.required<ElementRef<HTMLCanvasElement>>('pad');

  /** The signature as a PNG data URL, or null when the pad is empty. */
  readonly changed = output<string | null>();

  readonly strokes = signal(0);
  readonly empty = computed(() => this.strokes() === 0);

  private context: CanvasRenderingContext2D | null = null;
  private drawing = false;

  ngAfterViewInit(): void {
    const canvas = this.canvas().nativeElement;
    const ratio = window.devicePixelRatio || 1;
    const box = canvas.getBoundingClientRect();
    canvas.width = Math.max(1, Math.round((box.width || 320) * ratio));
    canvas.height = Math.max(1, Math.round((box.height || 160) * ratio));
    this.context = canvas.getContext('2d');
    if (this.context) {
      this.context.scale(ratio, ratio);
      this.context.lineWidth = 2.4;
      this.context.lineCap = 'round';
      this.context.lineJoin = 'round';
      this.context.strokeStyle = '#111827';
      this.paper();
    }
  }

  start(event: PointerEvent): void {
    if (!this.context) {
      return;
    }
    event.preventDefault();
    this.canvas().nativeElement.setPointerCapture?.(event.pointerId);
    this.drawing = true;
    const { x, y } = this.point(event);
    this.context.beginPath();
    this.context.moveTo(x, y);
    // A tap is a dot, not nothing.
    this.context.lineTo(x + 0.1, y + 0.1);
    this.context.stroke();
  }

  move(event: PointerEvent): void {
    if (!this.drawing || !this.context) {
      return;
    }
    event.preventDefault();
    const { x, y } = this.point(event);
    this.context.lineTo(x, y);
    this.context.stroke();
  }

  end(): void {
    if (!this.drawing) {
      return;
    }
    this.drawing = false;
    this.strokes.update((n) => n + 1);
    this.changed.emit(this.canvas().nativeElement.toDataURL('image/png'));
  }

  clear(): void {
    this.paper();
    this.strokes.set(0);
    this.changed.emit(null);
  }

  /** White, so the saved PNG reads the same on any background. */
  private paper(): void {
    if (!this.context) {
      return;
    }
    const canvas = this.canvas().nativeElement;
    this.context.save();
    this.context.setTransform(1, 0, 0, 1, 0, 0);
    this.context.fillStyle = '#fff';
    this.context.fillRect(0, 0, canvas.width, canvas.height);
    this.context.restore();
  }

  private point(event: PointerEvent): { x: number; y: number } {
    const box = this.canvas().nativeElement.getBoundingClientRect();
    return { x: event.clientX - box.left, y: event.clientY - box.top };
  }
}
