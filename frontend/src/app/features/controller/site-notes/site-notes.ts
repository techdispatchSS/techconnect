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
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';

import { ControllerApiService } from '../controller-api.service';
import { Incident } from '../controller.models';

/**
 * The notes a controller keeps on an incident for whoever goes to site (#87): how to get in, the
 * equipment there, and what is already in stock on site. The technician sees them on the job.
 */
@Component({
  selector: 'app-site-notes',
  imports: [ReactiveFormsModule],
  templateUrl: './site-notes.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './site-notes.scss',
})
export class SiteNotes {
  private readonly api = inject(ControllerApiService);
  private readonly fb = inject(FormBuilder).nonNullable;

  readonly incident = input.required<Incident>();
  readonly saved = output<Incident>();

  readonly editing = signal(false);
  readonly saving = signal(false);
  readonly error = signal<string | null>(null);
  readonly hasNotes = computed(() => {
    const incident = this.incident();
    return !!(incident.accessNotes || incident.infrastructureType || incident.inventoryNotes);
  });

  readonly form = this.fb.group({
    accessNotes: ['', [Validators.maxLength(4000)]],
    infrastructureType: ['', [Validators.maxLength(128)]],
    inventoryNotes: ['', [Validators.maxLength(4000)]],
  });

  edit(): void {
    const incident = this.incident();
    this.form.setValue({
      accessNotes: incident.accessNotes ?? '',
      infrastructureType: incident.infrastructureType ?? '',
      inventoryNotes: incident.inventoryNotes ?? '',
    });
    this.error.set(null);
    this.editing.set(true);
  }

  cancel(): void {
    this.editing.set(false);
  }

  save(): void {
    if (this.form.invalid || this.saving()) {
      this.form.markAllAsTouched();
      return;
    }
    const value = this.form.getRawValue();
    this.saving.set(true);
    this.error.set(null);
    this.api
      .updateSiteNotes(this.incident().id, {
        accessNotes: value.accessNotes.trim() || null,
        infrastructureType: value.infrastructureType.trim() || null,
        inventoryNotes: value.inventoryNotes.trim() || null,
      })
      .subscribe({
        next: (incident) => {
          this.saving.set(false);
          this.editing.set(false);
          this.saved.emit(incident);
        },
        error: (error: unknown) => {
          this.saving.set(false);
          this.error.set(
            (error instanceof HttpErrorResponse &&
              (error.error as { error?: string } | null)?.error) ||
              "Couldn't save the site notes. Try again.",
          );
        },
      });
  }
}
