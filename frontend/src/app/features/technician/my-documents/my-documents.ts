import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, OnInit, inject, signal, ChangeDetectionStrategy } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';

import {
  DOCUMENT_KIND_LABELS,
  DocumentKind,
  expiryLabel,
} from '../../../shared/expiring-documents/expiring-documents';
import { TechnicianApiService } from '../technician-api.service';
import { TechnicianDocument } from '../technician.models';

/** Something other than spaces. */
const NOT_BLANK = /\S/;

/** What a technician can upload: everything but the retired "qualification". */
const KINDS: DocumentKind[] = [
  'CERTIFICATE',
  'ID_DOCUMENT',
  'PROOF_OF_RESIDENCE',
  'MATRIC_CERTIFICATE',
];

/**
 * The technician's documents (#92): what they sent with their application and what they have
 * uploaded since, with expiry dates. They add new ones (an OEM certification, say) and renew
 * ones that are about to expire; they are reminded 30 and 7 days before.
 */
@Component({
  selector: 'app-my-documents',
  imports: [DatePipe, ReactiveFormsModule],
  templateUrl: './my-documents.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './my-documents.scss',
})
export class MyDocuments implements OnInit {
  private readonly api = inject(TechnicianApiService);
  private readonly fb = inject(FormBuilder).nonNullable;

  readonly kinds = KINDS;
  readonly kindLabels = DOCUMENT_KIND_LABELS;
  readonly expiryLabel = expiryLabel;

  readonly documents = signal<TechnicianDocument[] | null>(null);
  readonly loadFailed = signal(false);

  /** The upload form is open: for a new document, or to renew `renewing`. */
  readonly adding = signal(false);
  readonly renewing = signal<TechnicianDocument | null>(null);
  readonly file = signal<File | null>(null);
  readonly saving = signal(false);
  readonly error = signal<string | null>(null);
  readonly downloadError = signal<string | null>(null);

  readonly form = this.fb.group({
    kind: ['CERTIFICATE' as DocumentKind, Validators.required],
    title: ['', [Validators.required, Validators.pattern(NOT_BLANK), Validators.maxLength(255)]],
    manufacturer: ['', [Validators.maxLength(255)]],
    expiresOn: [''],
  });

  ngOnInit(): void {
    this.load();
  }

  startNew(): void {
    this.renewing.set(null);
    this.form.reset({ kind: 'CERTIFICATE', title: '', manufacturer: '', expiresOn: '' });
    this.open();
  }

  startRenewal(document: TechnicianDocument): void {
    this.renewing.set(document);
    this.form.reset({
      kind: document.kind === 'QUALIFICATION' ? 'CERTIFICATE' : document.kind,
      title: document.title,
      manufacturer: document.manufacturer ?? '',
      expiresOn: '',
    });
    this.open();
  }

  cancel(): void {
    this.adding.set(false);
    this.renewing.set(null);
  }

  chooseFile(event: Event): void {
    const input = event.target as HTMLInputElement;
    this.file.set(input.files?.[0] ?? null);
  }

  save(): void {
    if (this.saving()) {
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      this.error.set('Give the document a name.');
      return;
    }
    const file = this.file();
    if (!file) {
      this.error.set('Choose the file to upload: a PDF or a photo.');
      return;
    }
    const value = this.form.getRawValue();
    this.saving.set(true);
    this.error.set(null);
    this.api
      .uploadDocument(
        {
          kind: value.kind,
          title: value.title.trim(),
          manufacturer: value.kind === 'CERTIFICATE' ? value.manufacturer.trim() || null : null,
          expiresOn: value.expiresOn || null,
          renews: this.renewing(),
        },
        file,
        file.name,
      )
      .subscribe({
        next: () => {
          this.saving.set(false);
          this.cancel();
          this.load();
        },
        error: (error: unknown) => {
          this.saving.set(false);
          this.error.set(
            (error instanceof HttpErrorResponse &&
              (error.error as { error?: string } | null)?.error) ||
              "Couldn't upload the document. Try again.",
          );
        },
      });
  }

  download(document: TechnicianDocument): void {
    this.downloadError.set(null);
    this.api.downloadDocument(document).subscribe({
      error: () => this.downloadError.set(`Couldn't download ${document.title}. Try again.`),
    });
  }

  load(): void {
    this.api.documents().subscribe({
      next: (documents) => {
        this.documents.set(documents);
        this.loadFailed.set(false);
      },
      error: () => this.loadFailed.set(true),
    });
  }

  private open(): void {
    this.file.set(null);
    this.error.set(null);
    this.adding.set(true);
  }
}
