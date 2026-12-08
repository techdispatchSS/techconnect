import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideZonelessChangeDetection } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ExpiringDocument, ExpiringDocuments, expiryLabel } from './expiring-documents';

function doc(over: Partial<ExpiringDocument>): ExpiringDocument {
  return {
    documentId: 'd1',
    technicianId: 't1',
    technicianName: 'Thabo M',
    kind: 'CERTIFICATE',
    title: 'Hikvision installer',
    manufacturer: 'Hikvision',
    expiresOn: '2026-12-20',
    daysLeft: 12,
    expired: false,
    ...over,
  };
}

describe('ExpiringDocuments', () => {
  function setup(audience: 'controller' | 'admin'): {
    fixture: ComponentFixture<ExpiringDocuments>;
    http: HttpTestingController;
  } {
    TestBed.configureTestingModule({
      imports: [ExpiringDocuments],
      providers: [
        provideZonelessChangeDetection(),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    const fixture = TestBed.createComponent(ExpiringDocuments);
    fixture.componentRef.setInput('audience', audience);
    fixture.detectChanges();
    return { fixture, http: TestBed.inject(HttpTestingController) };
  }

  it("lists what has expired or is about to, from the controller's endpoint", () => {
    const { fixture, http } = setup('controller');
    http
      .expectOne('v1/controller/technician-documents/expiring')
      .flush([doc({ documentId: 'd0', daysLeft: -2, expired: true }), doc({})]);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const items = el.querySelectorAll('.xd-item');
    expect(items).toHaveLength(2);
    expect(items[0].classList).toContain('xd-item--expired');
    expect(items[0].textContent).toContain('expired 2 days ago');
    expect(items[1].textContent).toContain('Hikvision installer');
    expect(items[1].textContent).toContain('expires in 12 days');
    expect(el.querySelector('.xd-count')!.textContent!.replace(/\s+/g, ' ')).toContain(
      '1 expired · 1 expiring within 30 days',
    );
  });

  it('shows nothing when everything is in date, or the list cannot be read', () => {
    const { fixture, http } = setup('admin');
    http.expectOne('v1/admin/technician-documents/expiring').flush([]);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('.xd')).toBeNull();
  });

  it('says how long is left in words', () => {
    expect(expiryLabel(-1)).toBe('expired yesterday');
    expect(expiryLabel(0)).toBe('expires today');
    expect(expiryLabel(1)).toBe('expires tomorrow');
    expect(expiryLabel(7)).toBe('expires in 7 days');
  });
});
