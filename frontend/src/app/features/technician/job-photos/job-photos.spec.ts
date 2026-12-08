import { HttpErrorResponse } from '@angular/common/http';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideZonelessChangeDetection } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';

import { JobDetail, JobPhoto, JobStatus, PhotoPhase } from '../../controller/controller.models';
import { TechnicianApiService } from '../technician-api.service';
import { MyJob } from '../technician.models';
import { JobPhotos } from './job-photos';
import { PhotoShrinker } from './photo-shrinker.service';

function detail(status: JobStatus, photos: JobPhoto[] = []): JobDetail {
  return { job: { status }, photos } as unknown as JobDetail;
}

function photo(id: string, phase: PhotoPhase, takenAfterWork = false): JobPhoto {
  return { id, phase, uploadedAt: '2026-12-02T08:00:00Z', takenAfterWork };
}

describe('JobPhotos', () => {
  let api: { addPhoto: ReturnType<typeof vi.fn>; removePhoto: ReturnType<typeof vi.fn> };
  const shrunk = new Blob(['jpeg'], { type: 'image/jpeg' });

  function setup(current: JobDetail): ComponentFixture<JobPhotos> {
    TestBed.configureTestingModule({
      imports: [JobPhotos],
      providers: [
        provideZonelessChangeDetection(),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: TechnicianApiService, useValue: api },
        { provide: PhotoShrinker, useValue: { shrink: () => Promise.resolve(shrunk) } },
      ],
    });
    const fixture = TestBed.createComponent(JobPhotos);
    fixture.componentRef.setInput('jobId', 'j1');
    fixture.componentRef.setInput('detail', current);
    fixture.detectChanges();
    return fixture;
  }

  function el(fixture: ComponentFixture<JobPhotos>): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function choose(fixture: ComponentFixture<JobPhotos>, index: number): Promise<void> {
    const input = el(fixture).querySelectorAll<HTMLInputElement>('input[type="file"]')[index];
    const file = new File(['raw'], 'IMG_0001.jpg', { type: 'image/jpeg' });
    Object.defineProperty(input, 'files', { value: [file], configurable: true });
    return fixture.componentInstance.chosen(index === 0 ? 'BEFORE' : 'AFTER', {
      target: input,
    } as unknown as Event);
  }

  /** Sends go through the phone's outbox (#88), which answers a moment later. */
  async function settle(fixture: ComponentFixture<JobPhotos>): Promise<void> {
    await new Promise((resolve) => setTimeout(resolve, 0));
    fixture.detectChanges();
  }

  beforeEach(() => {
    api = { addPhoto: vi.fn(), removePhoto: vi.fn() };
  });

  it('opens the camera for before photos on site, but not yet for after photos', () => {
    const fixture = setup(detail('ON_SITE'));
    const inputs = el(fixture).querySelectorAll<HTMLInputElement>('input[type="file"]');

    // Before photos, and the optional serial plates of replaced parts.
    expect(inputs.length).toBe(2);
    expect(inputs[0].getAttribute('capture')).toBe('environment');
    expect(el(fixture).textContent).toContain('Take a before photo');
    expect(el(fixture).textContent).toContain('1 needed');
    expect(el(fixture).textContent).toContain('up to 2 of each');
    expect(el(fixture).textContent).not.toContain('After the work');
  });

  it('takes optional photos of replaced parts on site, a few more than the others', async () => {
    const job = { detail: detail('WORK_STARTED', [photo('p9', 'PART')]) } as MyJob;
    api.addPhoto.mockReturnValue(of(job));
    const fixture = setup(detail('WORK_STARTED'));
    expect(el(fixture).textContent).toContain('Replaced parts');
    expect(el(fixture).textContent).toContain('optional');
    expect(el(fixture).textContent).toContain('Photograph a serial plate');

    const input = el(fixture).querySelectorAll<HTMLInputElement>('input[type="file"]')[1];
    Object.defineProperty(input, 'files', {
      value: [new File(['raw'], 'plate.jpg', { type: 'image/jpeg' })],
      configurable: true,
    });
    await fixture.componentInstance.chosen('PART', { target: input } as unknown as Event);
    await settle(fixture);

    expect(api.addPhoto).toHaveBeenCalledWith('j1', 'PART', shrunk, expect.any(String));
    TestBed.resetTestingModule();
    const full = setup(
      detail(
        'WORK_STARTED',
        ['a', 'b', 'c', 'd', 'e'].map((id) => photo(id, 'PART')),
      ),
    );
    expect(el(full).textContent).toContain('5 of 5');
    expect(el(full).textContent).not.toContain('Photograph a serial plate');
  });

  it('says before photos wait until arrival', () => {
    const fixture = setup(detail('EN_ROUTE'));

    expect(el(fixture).querySelector('input[type="file"]')).toBeNull();
    expect(el(fixture).textContent).toContain("once you're on site");
  });

  it('sends the shrunk photo and hands the page the updated job', async () => {
    const job = { detail: detail('COMPLETE', [photo('p1', 'AFTER')]) } as MyJob;
    api.addPhoto.mockReturnValue(of(job));
    const fixture = setup(detail('COMPLETE'));
    const changed = vi.fn();
    fixture.componentInstance.changed.subscribe(changed);

    await choose(fixture, 1);
    await settle(fixture);

    expect(api.addPhoto).toHaveBeenCalledWith('j1', 'AFTER', shrunk, expect.any(String));
    expect(changed).toHaveBeenCalledWith(job);
  });

  it("says why the server wouldn't take it", async () => {
    api.addPhoto.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 400,
            error: { error: 'The photo must be a JPG or PNG image.' },
          }),
      ),
    );
    const fixture = setup(detail('ON_SITE'));

    await choose(fixture, 0);
    await settle(fixture);

    expect(el(fixture).textContent).toContain('The photo must be a JPG or PNG image.');
  });

  it('stops offering a third photo, marks a late before photo, and locks once submitted', () => {
    const two = [1, 2].map((n) => photo(`b${n}`, 'BEFORE', n === 2));
    const full = setup(detail('COMPLETE', two));
    expect(el(full).textContent).not.toContain('Take a before photo');
    expect(el(full).textContent).toContain('Taken after the work');
    expect(el(full).textContent).toContain('2 of 2');
    expect(el(full).querySelectorAll('.jp-remove').length).toBe(2);

    TestBed.resetTestingModule();
    const locked = setup(detail('SUBMITTED', two));
    expect(el(locked).querySelector('input[type="file"]')).toBeNull();
    expect(el(locked).querySelector('.jp-remove')).toBeNull();
  });

  describe('where the camera can open inside the page', () => {
    beforeEach(() => {
      // Never answers: the camera itself is CameraCapture's business.
      Object.defineProperty(navigator, 'mediaDevices', {
        value: { getUserMedia: () => new Promise(() => undefined) },
        configurable: true,
      });
    });

    afterEach(() => Reflect.deleteProperty(navigator, 'mediaDevices'));

    it("opens it instead of the phone's camera app, and still offers the gallery", () => {
      const fixture = setup(detail('ON_SITE'));
      const inputs = el(fixture).querySelectorAll<HTMLInputElement>('input[type="file"]');

      // One gallery picker for before photos, one for optional part photos.
      expect(inputs.length).toBe(2);
      inputs.forEach((input) => expect(input.hasAttribute('capture')).toBe(false));
      expect(el(fixture).textContent).toContain('or choose a photo already on the phone');

      const take = Array.from(el(fixture).querySelectorAll('button')).find((b) =>
        b.textContent?.includes('Take a before photo'),
      )!;
      take.click();
      fixture.detectChanges();

      expect(el(fixture).querySelector('app-camera-capture')).not.toBeNull();
      expect(fixture.componentInstance.cameraFor()).toBe('BEFORE');
    });

    it('sends the photo as taken (already small) and closes the camera', async () => {
      const job = { detail: detail('ON_SITE', [photo('b1', 'BEFORE')]) } as MyJob;
      api.addPhoto.mockReturnValue(of(job));
      const fixture = setup(detail('ON_SITE'));
      const frame = new Blob(['frame'], { type: 'image/jpeg' });
      fixture.componentInstance.openCamera('BEFORE');

      fixture.componentInstance.photographed('BEFORE', frame);
      await settle(fixture);

      expect(api.addPhoto).toHaveBeenCalledWith('j1', 'BEFORE', frame, expect.any(String));
      expect(fixture.componentInstance.cameraFor()).toBeNull();
    });

    it("falls back to the phone's camera app when the camera won't open", () => {
      const fixture = setup(detail('ON_SITE'));
      fixture.componentInstance.openCamera('BEFORE');

      fixture.componentInstance.cameraFailed();
      fixture.detectChanges();

      const input = el(fixture).querySelector<HTMLInputElement>('input[type="file"]')!;
      expect(input.getAttribute('capture')).toBe('environment');
      expect(el(fixture).querySelector('app-camera-capture')).toBeNull();
      expect(el(fixture).textContent).toContain("couldn't open inside the app");
    });
  });

  it('removes a photo before the card goes in', () => {
    const job = { detail: detail('ON_SITE') } as MyJob;
    api.removePhoto.mockReturnValue(of(job));
    const fixture = setup(detail('ON_SITE', [photo('b1', 'BEFORE')]));

    (el(fixture).querySelector('.jp-remove') as HTMLButtonElement).click();

    expect(api.removePhoto).toHaveBeenCalledWith('j1', 'b1');
  });
});
