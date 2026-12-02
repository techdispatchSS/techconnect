import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideZonelessChangeDetection } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { AuthImage } from './auth-image';

describe('AuthImage', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AuthImage],
      providers: [
        provideZonelessChangeDetection(),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    URL.createObjectURL = vi.fn(() => 'blob:photo');
    URL.revokeObjectURL = vi.fn();
  });

  it('fetches the image with the API client and shows it, then lets it go', () => {
    const fixture = TestBed.createComponent(AuthImage);
    fixture.componentRef.setInput('src', '/v1/controller/jobs/j1/signature');
    fixture.componentRef.setInput('alt', 'Signature');
    fixture.detectChanges();

    const http = TestBed.inject(HttpTestingController);
    const request = http.expectOne('/v1/controller/jobs/j1/signature');
    expect(request.request.responseType).toBe('blob');
    request.flush(new Blob(['png'], { type: 'image/png' }));
    fixture.detectChanges();

    const img = (fixture.nativeElement as HTMLElement).querySelector('img')!;
    expect(img.getAttribute('src')).toBe('blob:photo');
    expect(img.alt).toBe('Signature');

    fixture.destroy();
    expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:photo');
  });

  it('says so when the image cannot be had', () => {
    const fixture = TestBed.createComponent(AuthImage);
    fixture.componentRef.setInput('src', '/v1/controller/jobs/j1/photos/p1');
    fixture.detectChanges();

    TestBed.inject(HttpTestingController)
      .expectOne('/v1/controller/jobs/j1/photos/p1')
      .flush(null, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Image unavailable');
  });
});
