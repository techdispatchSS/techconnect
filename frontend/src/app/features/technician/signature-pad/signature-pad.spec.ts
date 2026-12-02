import { provideZonelessChangeDetection } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { SignaturePad } from './signature-pad';

describe('SignaturePad', () => {
  let fixture: ComponentFixture<SignaturePad>;
  let context: Record<string, ReturnType<typeof vi.fn> | string | number>;

  beforeEach(() => {
    // jsdom has no canvas drawing: stand in a context that records nothing.
    context = {};
    for (const name of [
      'scale',
      'beginPath',
      'moveTo',
      'lineTo',
      'stroke',
      'save',
      'restore',
      'setTransform',
      'fillRect',
    ]) {
      context[name] = vi.fn();
    }
    vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(
      context as unknown as CanvasRenderingContext2D,
    );
    vi.spyOn(HTMLCanvasElement.prototype, 'toDataURL').mockReturnValue('data:image/png;base64,SIG');
    TestBed.configureTestingModule({
      imports: [SignaturePad],
      providers: [provideZonelessChangeDetection()],
    });
    fixture = TestBed.createComponent(SignaturePad);
    fixture.detectChanges();
  });

  afterEach(() => vi.restoreAllMocks());

  function canvas(): HTMLCanvasElement {
    return (fixture.nativeElement as HTMLElement).querySelector('canvas')!;
  }

  function stroke(): void {
    const at = { clientX: 20, clientY: 30, pointerId: 1, bubbles: true };
    canvas().dispatchEvent(new PointerEvent('pointerdown', at));
    canvas().dispatchEvent(new PointerEvent('pointermove', { ...at, clientX: 60 }));
    canvas().dispatchEvent(new PointerEvent('pointerup', at));
    fixture.detectChanges();
  }

  it('hands over the drawing as a PNG after each stroke', () => {
    const changed = vi.fn();
    fixture.componentInstance.changed.subscribe(changed);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Sign here');

    stroke();

    expect(changed).toHaveBeenCalledWith('data:image/png;base64,SIG');
    expect(context['lineTo']).toHaveBeenCalled();
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Sign here');
  });

  it('clears back to empty', () => {
    const changed = vi.fn();
    fixture.componentInstance.changed.subscribe(changed);
    stroke();

    const clear = (fixture.nativeElement as HTMLElement).querySelector('button')!;
    clear.click();
    fixture.detectChanges();

    expect(changed).toHaveBeenLastCalledWith(null);
    expect(clear.disabled).toBe(true);
  });
});
