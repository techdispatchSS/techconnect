import { HttpErrorResponse } from '@angular/common/http';
import { provideZonelessChangeDetection } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';

import { TechnicianApiService } from '../technician-api.service';
import { TechnicianDocument } from '../technician.models';
import { MyDocuments } from './my-documents';

function doc(over: Partial<TechnicianDocument>): TechnicianDocument {
  return {
    id: 'd1',
    source: 'UPLOADED',
    kind: 'CERTIFICATE',
    title: 'Hikvision installer',
    manufacturer: 'Hikvision',
    expiresOn: '2026-12-28',
    daysLeft: 20,
    state: 'EXPIRING',
    filename: 'cert.pdf',
    contentType: 'application/pdf',
    sizeBytes: 1000,
    uploadedAt: '2026-01-01T00:00:00Z',
    ...over,
  };
}

describe('MyDocuments', () => {
  let documents: ReturnType<typeof vi.fn>;
  let uploadDocument: ReturnType<typeof vi.fn>;
  let downloadDocument: ReturnType<typeof vi.fn>;

  function setup(list: TechnicianDocument[]): ComponentFixture<MyDocuments> {
    documents = vi.fn(() => of(list));
    uploadDocument = vi.fn(() => of(doc({ id: 'new' })));
    downloadDocument = vi.fn(() => of(undefined));
    TestBed.configureTestingModule({
      imports: [MyDocuments],
      providers: [
        provideZonelessChangeDetection(),
        {
          provide: TechnicianApiService,
          useValue: { documents, uploadDocument, downloadDocument },
        },
      ],
    });
    const fixture = TestBed.createComponent(MyDocuments);
    fixture.detectChanges();
    return fixture;
  }

  const el = (fixture: ComponentFixture<MyDocuments>): HTMLElement => fixture.nativeElement;
  const button = (fixture: ComponentFixture<MyDocuments>, text: string): HTMLButtonElement =>
    Array.from(el(fixture).querySelectorAll<HTMLButtonElement>('button')).find((b) =>
      b.textContent?.includes(text),
    )!;
  const text = (fixture: ComponentFixture<MyDocuments>): string =>
    (el(fixture).textContent ?? '').replace(/\s+/g, ' ');

  function chooseFile(fixture: ComponentFixture<MyDocuments>): File {
    const file = new File(['%PDF-1.4'], 'renewed.pdf', { type: 'application/pdf' });
    const input = el(fixture).querySelector<HTMLInputElement>('#md-file')!;
    Object.defineProperty(input, 'files', { value: [file] });
    input.dispatchEvent(new Event('change'));
    return file;
  }

  it('lists each document with its expiry, and where it came from', () => {
    const fixture = setup([
      doc({
        id: 'd0',
        title: 'Paxton cert',
        state: 'EXPIRED',
        daysLeft: -3,
        expiresOn: '2026-12-05',
      }),
      doc({}),
      doc({
        id: 'a1',
        source: 'APPLICATION',
        kind: 'ID_DOCUMENT',
        title: 'ID card',
        manufacturer: null,
        expiresOn: null,
        daysLeft: null,
        state: 'NO_EXPIRY',
      }),
    ]);

    const items = el(fixture).querySelectorAll('.md-item');
    expect(items).toHaveLength(3);
    expect(items[0].classList).toContain('md-item--expired');
    expect(items[0].textContent).toContain('expired 3 days ago');
    expect(items[1].textContent).toContain('Hikvision');
    expect(items[1].textContent).toContain('expires in 20 days');
    expect(items[2].textContent).toContain('from your application');
    expect(items[2].textContent).toContain('No expiry date');
  });

  it('renews a document with the new file and expiry date', () => {
    const original = doc({});
    const fixture = setup([original]);

    button(fixture, 'Upload renewal').click();
    fixture.detectChanges();
    expect(text(fixture)).toContain('Renew Hikvision installer');
    expect(el(fixture).querySelector<HTMLInputElement>('#md-title')!.value).toBe(
      'Hikvision installer',
    );

    const expires = el(fixture).querySelector<HTMLInputElement>('#md-expires')!;
    expires.value = '2028-12-01';
    expires.dispatchEvent(new Event('input'));
    const file = chooseFile(fixture);
    button(fixture, 'Upload').click();
    fixture.detectChanges();

    expect(uploadDocument).toHaveBeenCalledWith(
      {
        kind: 'CERTIFICATE',
        title: 'Hikvision installer',
        manufacturer: 'Hikvision',
        expiresOn: '2028-12-01',
        renews: original,
      },
      file,
      'renewed.pdf',
    );
    expect(documents).toHaveBeenCalledTimes(2);
    expect(el(fixture).querySelector('#md-file')).toBeNull();
  });

  it('asks for the file, and shows what the server refused', () => {
    const fixture = setup([]);
    button(fixture, 'Add a document').click();
    fixture.detectChanges();

    const title = el(fixture).querySelector<HTMLInputElement>('#md-title')!;
    title.value = 'Cisco CCNA';
    title.dispatchEvent(new Event('input'));
    button(fixture, 'Upload').click();
    fixture.detectChanges();
    expect(uploadDocument).not.toHaveBeenCalled();
    expect(text(fixture)).toContain('Choose the file to upload');

    uploadDocument.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 400,
            error: { error: 'That expiry date has already passed.' },
          }),
      ),
    );
    chooseFile(fixture);
    button(fixture, 'Upload').click();
    fixture.detectChanges();
    expect(text(fixture)).toContain('That expiry date has already passed.');
    expect(el(fixture).querySelector('#md-file')).not.toBeNull();
  });

  it('downloads a document', () => {
    const fixture = setup([doc({})]);
    button(fixture, 'Download').click();
    expect(downloadDocument).toHaveBeenCalledWith(doc({}));
  });
});
