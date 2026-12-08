import { HttpErrorResponse } from '@angular/common/http';
import { provideZonelessChangeDetection } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';

import { ControllerApiService } from '../controller-api.service';
import { Incident } from '../controller.models';
import { SiteNotes } from './site-notes';

function incident(overrides: Partial<Incident> = {}): Incident {
  return {
    id: 'i1',
    ticketRef: 'FD-1042',
    clientName: 'Acme Mining',
    siteAddress: '12 Main Rd, Sandton',
    siteLatitude: null,
    siteLongitude: null,
    issueType: 'CCTV',
    priority: 'HIGH',
    sla: null,
    status: 'NEW',
    overdue: false,
    contactName: null,
    contactPhone: null,
    description: null,
    additionalNotes: null,
    accessNotes: null,
    infrastructureType: null,
    inventoryNotes: null,
    slaDueAt: null,
    createdAt: '2026-12-01T08:00:00Z',
    requiredSkills: [],
    hasDispatch: false,
    dispatch: null,
    returnVisit: null,
    ...overrides,
  };
}

describe('SiteNotes', () => {
  let api: { updateSiteNotes: ReturnType<typeof vi.fn> };

  function setup(start: Incident): ComponentFixture<SiteNotes> {
    TestBed.configureTestingModule({
      imports: [SiteNotes],
      providers: [
        provideZonelessChangeDetection(),
        { provide: ControllerApiService, useValue: api },
      ],
    });
    const fixture = TestBed.createComponent(SiteNotes);
    fixture.componentRef.setInput('incident', start);
    fixture.detectChanges();
    return fixture;
  }

  function el(fixture: ComponentFixture<SiteNotes>): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function type(fixture: ComponentFixture<SiteNotes>, selector: string, value: string): void {
    const field = el(fixture).querySelector(selector) as HTMLInputElement | HTMLTextAreaElement;
    field.value = value;
    field.dispatchEvent(new Event('input'));
  }

  beforeEach(() => {
    api = { updateSiteNotes: vi.fn() };
  });

  it('says there are none yet, and offers to add them', () => {
    const fixture = setup(incident());

    expect(el(fixture).textContent).toContain('None yet.');
    expect(el(fixture).querySelector('.sn-edit')?.textContent?.trim()).toBe('Add');
  });

  it('shows the notes the technician will see', () => {
    const fixture = setup(
      incident({ accessNotes: 'Gate code 4412', inventoryNotes: '2 spare cameras' }),
    );
    const text = el(fixture).textContent ?? '';

    expect(text).toContain('Gate code 4412');
    expect(text).toContain('2 spare cameras');
    expect(el(fixture).querySelector('.sn-edit')?.textContent?.trim()).toBe('Edit');
  });

  it('saves what was typed, blanks as nothing, and hands back the incident', () => {
    const fixture = setup(incident({ infrastructureType: 'Old NVR' }));
    const updated = incident({ accessNotes: 'Keys at reception' });
    api.updateSiteNotes.mockReturnValue(of(updated));
    const saved = vi.fn();
    fixture.componentInstance.saved.subscribe(saved);

    (el(fixture).querySelector('.sn-edit') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect((el(fixture).querySelector('#sn-infra') as HTMLInputElement).value).toBe('Old NVR');
    type(fixture, '#sn-access', '  Keys at reception ');
    type(fixture, '#sn-infra', '   ');
    (el(fixture).querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    fixture.detectChanges();

    expect(api.updateSiteNotes).toHaveBeenCalledWith('i1', {
      accessNotes: 'Keys at reception',
      infrastructureType: null,
      inventoryNotes: null,
    });
    expect(saved).toHaveBeenCalledWith(updated);
    expect(el(fixture).querySelector('form')).toBeNull();
  });

  it('keeps the form open and says why when saving fails', () => {
    const fixture = setup(incident());
    api.updateSiteNotes.mockReturnValue(
      throwError(
        () => new HttpErrorResponse({ status: 409, error: { error: 'Incident is closed.' } }),
      ),
    );

    (el(fixture).querySelector('.sn-edit') as HTMLButtonElement).click();
    fixture.detectChanges();
    (el(fixture).querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    fixture.detectChanges();

    expect(el(fixture).querySelector('[role="alert"]')?.textContent).toContain(
      'Incident is closed.',
    );
    expect(el(fixture).querySelector('form')).not.toBeNull();
  });
});
