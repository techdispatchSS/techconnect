import { HttpClient } from '@angular/common/http';
import { Component, OnInit, inject, input, signal, ChangeDetectionStrategy } from '@angular/core';

/** What a technician's document is (mirrors the backend `DocumentKind`). */
export type DocumentKind =
  'ID_DOCUMENT' | 'MATRIC_CERTIFICATE' | 'PROOF_OF_RESIDENCE' | 'CERTIFICATE' | 'QUALIFICATION';

export const DOCUMENT_KIND_LABELS: Record<DocumentKind, string> = {
  ID_DOCUMENT: 'ID document',
  MATRIC_CERTIFICATE: 'High school diploma',
  PROOF_OF_RESIDENCE: 'Proof of residence',
  CERTIFICATE: 'Certification',
  QUALIFICATION: 'Qualification',
};

/** A technician's document that has expired or expires within 30 days (#92). */
export interface ExpiringDocument {
  documentId: string;
  technicianId: string;
  technicianName: string;
  kind: DocumentKind;
  title: string;
  manufacturer: string | null;
  expiresOn: string;
  daysLeft: number;
  expired: boolean;
}

/** "expired 3 days ago", "expires today", "expires in 12 days". */
export function expiryLabel(daysLeft: number): string {
  if (daysLeft < -1) {
    return `expired ${-daysLeft} days ago`;
  }
  if (daysLeft === -1) {
    return 'expired yesterday';
  }
  if (daysLeft === 0) {
    return 'expires today';
  }
  return daysLeft === 1 ? 'expires tomorrow' : `expires in ${daysLeft} days`;
}

/**
 * Technicians' documents that have expired or are about to (#92), for the controller choosing
 * who to send and the manager looking after people. Says nothing at all when there are none.
 */
@Component({
  selector: 'app-expiring-documents',
  templateUrl: './expiring-documents.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './expiring-documents.scss',
})
export class ExpiringDocuments implements OnInit {
  private readonly http = inject(HttpClient);

  /** Whose list: the controller's or the manager's endpoint (the same list, behind each role). */
  readonly audience = input.required<'controller' | 'admin'>();

  readonly documents = signal<ExpiringDocument[]>([]);
  readonly kindLabels = DOCUMENT_KIND_LABELS;
  readonly expiryLabel = expiryLabel;

  ngOnInit(): void {
    this.http
      .get<ExpiringDocument[]>(`v1/${this.audience()}/technician-documents/expiring`)
      .subscribe({
        next: (documents) => this.documents.set(documents),
        // Not worth an error on a page about something else; the list simply isn't shown.
        error: () => this.documents.set([]),
      });
  }

  expiredCount(): number {
    return this.documents().filter((d) => d.expired).length;
  }
}
