import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  Component,
  computed,
  inject,
  input,
  output,
  signal,
  ChangeDetectionStrategy,
} from '@angular/core';
import { FormArray, FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';

import { TrimOnBlur } from '../../../shared/trim-on-blur';
import { REQUIRED_PER_PHASE } from '../job-photos/job-photos';
import { SignaturePad } from '../signature-pad/signature-pad';
import { JobSyncService } from '../offline/job-sync.service';
import { JobReport, MyJob } from '../technician.models';
import { RETURN_VISIT_LABELS, ReturnVisitReason } from '../../controller/controller.models';

/** The server's limit on parts in one report. */
const MAX_PARTS = 50;
/** Something other than spaces: the server refuses a blank required field. */
const NOT_BLANK = /\S/;

/**
 * The job card the technician submits once the work is complete (FR-06): what was done, why it
 * happened, the hours and the parts and materials used (#89), whether a return visit is needed
 * (#90), then the customer's sign-off — their name and a finger
 * signature, or why nobody could sign. Submitting locks the job for the controller to review, so
 * a failed attempt keeps everything typed (and signed), ready to try again.
 */
@Component({
  selector: 'app-job-report-form',
  imports: [DatePipe, ReactiveFormsModule, SignaturePad, TrimOnBlur],
  templateUrl: './job-report-form.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './job-report-form.scss',
})
export class JobReportForm {
  private readonly sync = inject(JobSyncService);
  private readonly fb = inject(FormBuilder).nonNullable;

  readonly jobId = input.required<string>();
  /** How many before and after photos the job has; the card needs at least one of each. */
  readonly photoCounts = input<{ before: number; after: number }>({ before: 0, after: 0 });
  /** The job as it stands after a successful submit. */
  readonly submitted = output<MyJob>();
  /** The server says this job can't be submitted any more: the page around it is out of date. */
  readonly stale = output<void>();

  readonly maxParts = MAX_PARTS;
  readonly returnReasons = Object.entries(RETURN_VISIT_LABELS) as [ReturnVisitReason, string][];
  readonly saving = signal(false);
  readonly error = signal<string | null>(null);
  /** The customer's signature as a PNG data URL; null until they sign. */
  readonly signature = signal<string | null>(null);
  /** Shown once a submit has found the sign-off incomplete. */
  readonly signOffTried = signal(false);
  readonly today = new Date();
  readonly photosMissing = computed(() => {
    const counts = this.photoCounts();
    return counts.before < REQUIRED_PER_PHASE || counts.after < REQUIRED_PER_PHASE;
  });

  readonly form = this.fb.group({
    resolutionNotes: [
      '',
      [Validators.required, Validators.pattern(NOT_BLANK), Validators.maxLength(4000)],
    ],
    rootCause: [
      '',
      [Validators.required, Validators.pattern(NOT_BLANK), Validators.maxLength(2000)],
    ],
    recommendations: ['', [Validators.maxLength(2000)]],
    labourHours: [
      null as number | null,
      [Validators.required, Validators.min(0), Validators.max(999.99)],
    ],
    parts: this.fb.array<ReturnType<JobReportForm['newPart']>>([]),
    /** Whether the work is finished, or someone has to go back (#90). */
    outcome: ['DONE' as 'DONE' | 'RETURN'],
    returnReason: ['' as ReturnVisitReason | ''],
    returnNotes: ['', [Validators.maxLength(2000)]],
    customerName: ['', [Validators.maxLength(200)]],
    customerUnavailable: [false],
    unavailableReason: ['', [Validators.maxLength(500)]],
  });

  /** Shown once a submit has found the return visit incomplete. */
  readonly returnTried = signal(false);

  /** What is still missing from a return visit, or null when it is complete or not asked for. */
  returnVisitProblem(): string | null {
    const value = this.form.getRawValue();
    if (value.outcome !== 'RETURN') {
      return null;
    }
    if (!value.returnReason) {
      return 'Say why a return visit is needed.';
    }
    return NOT_BLANK.test(value.returnNotes) ? null : 'Say what the return visit needs.';
  }

  /** What is still missing from the sign-off, or null when it is complete. */
  signOffProblem(): string | null {
    const value = this.form.getRawValue();
    if (value.customerUnavailable) {
      return NOT_BLANK.test(value.unavailableReason)
        ? null
        : 'Say why the customer could not sign.';
    }
    if (!NOT_BLANK.test(value.customerName)) {
      return 'Enter the name of the customer signing.';
    }
    return this.signature() ? null : 'Ask the customer to sign in the box.';
  }

  get parts(): FormArray<ReturnType<JobReportForm['newPart']>> {
    return this.form.controls.parts;
  }

  addPart(): void {
    if (this.parts.length < MAX_PARTS) {
      this.parts.push(this.newPart());
    }
  }

  removePart(index: number): void {
    this.parts.removeAt(index);
  }

  /** True once a field has been left wrong, or a submit has shown up that it is. */
  showError(control: { invalid: boolean; touched: boolean }): boolean {
    return control.invalid && control.touched;
  }

  submit(): void {
    if (this.saving()) {
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      this.error.set('Fill in the highlighted fields first.');
      return;
    }
    if (this.photosMissing()) {
      this.error.set('Add at least one photo from before the work and one from after it first.');
      return;
    }
    const returnProblem = this.returnVisitProblem();
    if (returnProblem) {
      this.returnTried.set(true);
      this.error.set(returnProblem);
      return;
    }
    const problem = this.signOffProblem();
    if (problem) {
      this.signOffTried.set(true);
      this.error.set(problem);
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    this.sync.report(this.jobId(), this.toReport()).then(
      ({ job }) => {
        this.saving.set(false);
        this.submitted.emit(job);
      },
      (error: unknown) => {
        this.saving.set(false);
        this.error.set(
          (error instanceof HttpErrorResponse &&
            (error.error as { error?: string } | null)?.error) ||
            "Couldn't submit the report. Your answers are still here, so try again.",
        );
        if (error instanceof HttpErrorResponse && error.status === 409) {
          this.stale.emit();
        }
      },
    );
  }

  private newPart() {
    return this.fb.group({
      name: ['', [Validators.required, Validators.pattern(NOT_BLANK), Validators.maxLength(255)]],
      quantity: [1, [Validators.required, Validators.min(1), Validators.max(10_000)]],
      partNumber: ['', [Validators.maxLength(128)]],
      serialNumber: ['', [Validators.maxLength(128)]],
    });
  }

  private toReport(): JobReport {
    const value = this.form.getRawValue();
    return {
      resolutionNotes: value.resolutionNotes.trim(),
      rootCause: value.rootCause.trim(),
      recommendations: value.recommendations.trim() || null,
      labourHours: value.labourHours as number,
      parts: value.parts.map((part) => ({
        name: part.name.trim(),
        quantity: part.quantity,
        serialNumber: part.serialNumber.trim() || null,
        partNumber: part.partNumber.trim() || null,
      })),
      returnVisit:
        value.outcome === 'RETURN' && value.returnReason
          ? { reason: value.returnReason, notes: value.returnNotes.trim() }
          : null,
      signOff: value.customerUnavailable
        ? {
            customerName: value.customerName.trim() || null,
            signaturePng: null,
            customerUnavailableReason: value.unavailableReason.trim(),
          }
        : {
            customerName: value.customerName.trim(),
            signaturePng: this.signature(),
            customerUnavailableReason: null,
          },
    };
  }
}
