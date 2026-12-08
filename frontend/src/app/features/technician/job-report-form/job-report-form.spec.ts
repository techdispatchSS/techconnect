import { HttpErrorResponse } from '@angular/common/http';
import { provideZonelessChangeDetection } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';

import { TechnicianApiService } from '../technician-api.service';
import { MyJob } from '../technician.models';
import { JobReportForm } from './job-report-form';

describe('JobReportForm', () => {
  let submitReport: ReturnType<typeof vi.fn>;
  let lastSeen: ReturnType<typeof vi.fn>;

  const SIGNATURE = 'data:image/png;base64,iVBORw0KGgo=';

  function setup(photos = { before: 2, after: 2 }): ComponentFixture<JobReportForm> {
    TestBed.configureTestingModule({
      imports: [JobReportForm],
      providers: [
        provideZonelessChangeDetection(),
        { provide: TechnicianApiService, useValue: { submitReport, lastSeen } },
      ],
    });
    const fixture = TestBed.createComponent(JobReportForm);
    fixture.componentRef.setInput('jobId', 'j1');
    fixture.componentRef.setInput('photoCounts', photos);
    fixture.detectChanges();
    return fixture;
  }

  function el(fixture: ComponentFixture<JobReportForm>): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function send(fixture: ComponentFixture<JobReportForm>): void {
    (el(fixture).querySelector('button[type="submit"]') as HTMLButtonElement).click();
    fixture.detectChanges();
  }

  /** Sending goes through the phone's outbox (#88), which answers a moment later. */
  async function settle(fixture: ComponentFixture<JobReportForm>): Promise<void> {
    await new Promise((resolve) => setTimeout(resolve, 0));
    fixture.detectChanges();
  }

  function fillRequired(fixture: ComponentFixture<JobReportForm>): void {
    fixture.componentInstance.form.patchValue({
      resolutionNotes: '  Replaced the PoE switch. ',
      rootCause: 'Failed switch.',
      labourHours: 2.5,
      customerName: ' Thandi Mokoena ',
    });
    fixture.componentInstance.signature.set(SIGNATURE);
  }

  beforeEach(() => {
    submitReport = vi.fn();
    lastSeen = vi.fn(() => null);
  });

  it('refuses to send until the required fields are filled, and says which', () => {
    const fixture = setup();

    send(fixture);

    expect(submitReport).not.toHaveBeenCalled();
    const text = el(fixture).textContent ?? '';
    expect(text).toContain('Say what was done.');
    expect(text).toContain('Say what caused it.');
    expect(text).toContain('Enter the hours worked');
  });

  it('does not accept only spaces as an answer', () => {
    const fixture = setup();
    fillRequired(fixture);
    fixture.componentInstance.form.patchValue({ rootCause: '   ' });

    send(fixture);

    expect(submitReport).not.toHaveBeenCalled();
    expect(el(fixture).textContent).toContain('Say what caused it.');
  });

  it('submits the tidied report and hands the page the submitted job', async () => {
    const job = { nextSteps: [] } as unknown as MyJob;
    submitReport.mockReturnValue(of(job));
    const fixture = setup();
    const submitted = vi.fn();
    fixture.componentInstance.submitted.subscribe(submitted);
    fillRequired(fixture);

    fixture.componentInstance.addPart();
    fixture.componentInstance.parts
      .at(0)
      .patchValue({ name: ' PoE switch ', quantity: 2, serialNumber: '  ', partNumber: ' DS-1 ' });
    send(fixture);
    await settle(fixture);

    expect(submitReport).toHaveBeenCalledWith(
      'j1',
      {
        resolutionNotes: 'Replaced the PoE switch.',
        rootCause: 'Failed switch.',
        recommendations: null,
        labourHours: 2.5,
        parts: [{ name: 'PoE switch', quantity: 2, serialNumber: null, partNumber: 'DS-1' }],
        signOff: {
          customerName: 'Thandi Mokoena',
          signaturePng: SIGNATURE,
          customerUnavailableReason: null,
        },
        returnVisit: null,
      },
      expect.any(String),
    );
    expect(submitted).toHaveBeenCalledWith(job);
  });

  it('asks why and what for when a return visit is needed, then sends it with the report', async () => {
    submitReport.mockReturnValue(of({ nextSteps: [] } as unknown as MyJob));
    const fixture = setup();
    fillRequired(fixture);

    const returnRadio = el(fixture).querySelector<HTMLInputElement>('input[value="RETURN"]')!;
    returnRadio.click();
    fixture.detectChanges();
    expect(el(fixture).querySelector('#jr-return-reason')).not.toBeNull();

    send(fixture);
    expect(submitReport).not.toHaveBeenCalled();
    expect(el(fixture).textContent).toContain('Say why a return visit is needed.');

    fixture.componentInstance.form.patchValue({ returnReason: 'PARTS', returnNotes: '   ' });
    send(fixture);
    expect(submitReport).not.toHaveBeenCalled();
    expect(el(fixture).textContent).toContain('Say what the return visit needs.');

    fixture.componentInstance.form.patchValue({ returnNotes: ' Motor ordered, ETA Thursday. ' });
    send(fixture);
    await settle(fixture);

    expect(submitReport).toHaveBeenCalledWith(
      'j1',
      expect.objectContaining({
        returnVisit: { reason: 'PARTS', notes: 'Motor ordered, ETA Thursday.' },
      }),
      expect.any(String),
    );
  });

  it('waits for the before and after photos', () => {
    const fixture = setup({ before: 1, after: 0 });
    fillRequired(fixture);

    send(fixture);

    expect(submitReport).not.toHaveBeenCalled();
    expect(el(fixture).textContent).toContain(
      'Add at least one photo from before the work and one from after it first.',
    );
  });

  it("needs the customer's name and signature", () => {
    const fixture = setup();
    fillRequired(fixture);
    fixture.componentInstance.signature.set(null);

    send(fixture);
    expect(submitReport).not.toHaveBeenCalled();
    expect(el(fixture).textContent).toContain('Ask the customer to sign in the box.');

    fixture.componentInstance.signature.set(SIGNATURE);
    fixture.componentInstance.form.patchValue({ customerName: '  ' });
    send(fixture);
    expect(submitReport).not.toHaveBeenCalled();
    expect(el(fixture).textContent).toContain('Enter the name of the customer signing.');
    expect(el(fixture).querySelector('app-signature-pad')).not.toBeNull();
  });

  it('sends the reason instead of a signature when no customer can sign', async () => {
    submitReport.mockReturnValue(of({} as MyJob));
    const fixture = setup();
    fillRequired(fixture);
    fixture.componentInstance.form.patchValue({ customerName: '', customerUnavailable: true });
    fixture.detectChanges();
    expect(el(fixture).querySelector('app-signature-pad')).toBeNull();

    send(fixture);
    expect(submitReport).not.toHaveBeenCalled();
    expect(el(fixture).textContent).toContain('Say why the customer could not sign.');

    fixture.componentInstance.form.patchValue({ unavailableReason: ' Site closed early ' });
    send(fixture);
    await settle(fixture);

    expect(submitReport).toHaveBeenCalledWith(
      'j1',
      expect.objectContaining({
        signOff: {
          customerName: null,
          signaturePng: null,
          customerUnavailableReason: 'Site closed early',
        },
      }),
      expect.any(String),
    );
  });

  it('holds back a part with no name until it is named or removed', async () => {
    submitReport.mockReturnValue(of({} as MyJob));
    const fixture = setup();
    fillRequired(fixture);
    fixture.componentInstance.addPart();
    fixture.detectChanges();

    send(fixture);
    expect(submitReport).not.toHaveBeenCalled();
    expect(el(fixture).textContent).toContain('Name the part, or remove it.');

    (el(fixture).querySelector('.jr-remove') as HTMLButtonElement).click();
    fixture.detectChanges();
    send(fixture);
    await settle(fixture);

    expect(submitReport).toHaveBeenCalledTimes(1);
  });

  it('keeps what was typed when the connection fails', async () => {
    submitReport.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 0 })));
    const fixture = setup();
    const stale = vi.fn();
    fixture.componentInstance.stale.subscribe(stale);
    fillRequired(fixture);

    send(fixture);
    await settle(fixture);

    expect(el(fixture).textContent).toContain('Your answers are still here');
    expect(fixture.componentInstance.form.value.rootCause).toBe('Failed switch.');
    expect(stale).not.toHaveBeenCalled();
  });

  it('says why, and tells the page, when the job can no longer be submitted', async () => {
    submitReport.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: { error: 'Only a completed job can be submitted. This one is submitted.' },
          }),
      ),
    );
    const fixture = setup();
    const stale = vi.fn();
    fixture.componentInstance.stale.subscribe(stale);
    fillRequired(fixture);

    send(fixture);
    await settle(fixture);

    expect(el(fixture).textContent).toContain('Only a completed job can be submitted.');
    expect(stale).toHaveBeenCalled();
  });

  it('saves the report on the phone when there is no signal, and shows it as sent in', async () => {
    submitReport.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 0 })));
    lastSeen.mockReturnValue({
      detail: { job: { id: 'j1', status: 'COMPLETE' }, history: [], photos: [], parts: [] },
      nextSteps: [],
    } as unknown as MyJob);
    const fixture = setup();
    const submitted = vi.fn();
    fixture.componentInstance.submitted.subscribe(submitted);
    fillRequired(fixture);

    send(fixture);
    await settle(fixture);

    const job = submitted.mock.calls[0][0] as MyJob;
    expect(job.detail.job.status).toBe('SUBMITTED');
    expect(job.detail.resolutionNotes).toBe('Replaced the PoE switch.');
    expect(job.detail.signOff?.customerName).toBe('Thandi Mokoena');
  });
});
