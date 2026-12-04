import { provideZonelessChangeDetection } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { CameraCapture, MAX_EDGE } from './camera-capture';

describe('CameraCapture', () => {
  let track: { stop: ReturnType<typeof vi.fn> };
  let getUserMedia: ReturnType<typeof vi.fn>;
  let drawn: { width: number; height: number } | null;

  async function setup(): Promise<ComponentFixture<CameraCapture>> {
    TestBed.configureTestingModule({
      imports: [CameraCapture],
      providers: [provideZonelessChangeDetection()],
    });
    const fixture = TestBed.createComponent(CameraCapture);
    fixture.componentRef.setInput('label', 'Before the work');
    fixture.detectChanges();
    await settle();
    fixture.detectChanges();
    return fixture;
  }

  function settle(): Promise<void> {
    return new Promise((resolve) => setTimeout(resolve));
  }

  function video(fixture: ComponentFixture<CameraCapture>): HTMLVideoElement {
    return (fixture.nativeElement as HTMLElement).querySelector('video')!;
  }

  beforeEach(() => {
    track = { stop: vi.fn() };
    getUserMedia = vi.fn().mockResolvedValue({ getTracks: () => [track] });
    Object.defineProperty(navigator, 'mediaDevices', {
      value: { getUserMedia },
      configurable: true,
    });
    vi.spyOn(HTMLMediaElement.prototype, 'play').mockResolvedValue(undefined);
    drawn = null;
    vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockImplementation(function (
      this: HTMLCanvasElement,
    ) {
      return {
        drawImage: () => (drawn = { width: this.width, height: this.height }),
      } as unknown as CanvasRenderingContext2D;
    } as never);
    vi.spyOn(HTMLCanvasElement.prototype, 'toBlob').mockImplementation((done) =>
      done(new Blob(['jpeg'], { type: 'image/jpeg' })),
    );
  });

  afterEach(() => {
    vi.restoreAllMocks();
    Reflect.deleteProperty(navigator, 'mediaDevices');
  });

  it('opens the back camera inside the page, without sound', async () => {
    const fixture = await setup();

    expect(getUserMedia).toHaveBeenCalledWith(
      expect.objectContaining({
        audio: false,
        video: expect.objectContaining({ facingMode: { ideal: 'environment' } }),
      }),
    );
    expect(fixture.componentInstance.ready()).toBe(true);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Before the work');
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Opening the camera');
  });

  it('takes the frame at a phone-friendly size, lets the camera go and hands over a JPEG', async () => {
    const fixture = await setup();
    Object.defineProperty(video(fixture), 'videoWidth', { value: 1920 });
    Object.defineProperty(video(fixture), 'videoHeight', { value: 1080 });
    const taken = vi.fn();
    fixture.componentInstance.taken.subscribe(taken);

    await fixture.componentInstance.capture();

    expect(drawn).toEqual({ width: MAX_EDGE, height: 900 });
    expect(taken).toHaveBeenCalledWith(expect.objectContaining({ type: 'image/jpeg' }));
    expect(track.stop).toHaveBeenCalled();
  });

  it('says so when the camera is refused, so the page can use the phone camera app', async () => {
    getUserMedia.mockRejectedValue(new DOMException('denied', 'NotAllowedError'));
    TestBed.configureTestingModule({
      imports: [CameraCapture],
      providers: [provideZonelessChangeDetection()],
    });
    const fixture = TestBed.createComponent(CameraCapture);
    const unavailable = vi.fn();
    fixture.componentInstance.unavailable.subscribe(unavailable);
    fixture.detectChanges();
    await settle();

    expect(unavailable).toHaveBeenCalled();
  });

  it('turns the camera off when cancelled', async () => {
    const fixture = await setup();
    const cancelled = vi.fn();
    fixture.componentInstance.cancelled.subscribe(cancelled);

    (
      (fixture.nativeElement as HTMLElement).querySelector('.cc-cancel') as HTMLButtonElement
    ).click();

    expect(track.stop).toHaveBeenCalled();
    expect(cancelled).toHaveBeenCalled();
  });

  it('turns the camera off if the page closes before it has opened', async () => {
    let open: (stream: unknown) => void = () => undefined;
    getUserMedia.mockReturnValue(new Promise((resolve) => (open = resolve)));
    TestBed.configureTestingModule({
      imports: [CameraCapture],
      providers: [provideZonelessChangeDetection()],
    });
    const fixture = TestBed.createComponent(CameraCapture);
    fixture.detectChanges();

    fixture.destroy();
    open({ getTracks: () => [track] });
    await settle();

    expect(track.stop).toHaveBeenCalled();
  });
});
