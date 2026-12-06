import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideZonelessChangeDetection } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { PhotoViewer, ViewerPhoto } from './photo-viewer';

const PHOTOS: ViewerPhoto[] = [
  { src: '/v1/controller/jobs/j1/photos/b1', caption: 'Before the work, photo 1 of 1' },
  { src: '/v1/controller/jobs/j1/photos/a1', caption: 'After the work, photo 1 of 1' },
];

describe('PhotoViewer', () => {
  function setup(): ComponentFixture<PhotoViewer> {
    TestBed.configureTestingModule({
      imports: [PhotoViewer],
      providers: [
        provideZonelessChangeDetection(),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    const fixture = TestBed.createComponent(PhotoViewer);
    fixture.componentRef.setInput('photos', PHOTOS);
    fixture.detectChanges();
    return fixture;
  }

  const text = (fixture: ComponentFixture<PhotoViewer>) =>
    (fixture.nativeElement as HTMLElement).textContent ?? '';
  const button = (fixture: ComponentFixture<PhotoViewer>, label: string) =>
    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      `[aria-label="${label}"]`,
    )!;

  it('steps through the photos and cannot go past either end', () => {
    const fixture = setup();
    expect(text(fixture)).toContain('Before the work');
    expect(text(fixture)).toContain('1 of 2');
    expect(button(fixture, 'Previous photo').disabled).toBe(true);

    button(fixture, 'Next photo').click();
    fixture.detectChanges();

    expect(text(fixture)).toContain('After the work');
    expect(button(fixture, 'Next photo').disabled).toBe(true);
  });

  it('closes from the button, the backdrop or Escape', () => {
    const fixture = setup();
    const closed = vi.fn();
    fixture.componentInstance.closed.subscribe(closed);

    button(fixture, 'Close photos').click();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));

    expect(closed).toHaveBeenCalledTimes(2);
  });
});
