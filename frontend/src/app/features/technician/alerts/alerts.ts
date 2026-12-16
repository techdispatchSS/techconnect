import { DatePipe } from '@angular/common';
import { Component, OnInit, inject, ChangeDetectionStrategy } from '@angular/core';
import { Router } from '@angular/router';

import { TechnicianAlert, TechnicianAlertType } from '../technician.models';
import { TechnicianAlertsService } from './technician-alerts.service';

const TYPE_LABELS: Record<TechnicianAlertType, string> = {
  JOB_CANCELLED: 'Job cancelled',
  JOB_REASSIGNED: 'Job reassigned',
  JOB_CHANGED: 'Job changed',
  CONTROLLER_NOTE: 'Note',
  DOCUMENT_EXPIRING: 'Document',
};

/**
 * Everything the technician has been told lately (#93): jobs taken off them or changed, notes
 * from the controller, documents about to expire. Tapping one opens what it is about.
 */
@Component({
  selector: 'app-technician-alerts',
  imports: [DatePipe],
  templateUrl: './alerts.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './alerts.scss',
})
export class Alerts implements OnInit {
  private readonly router = inject(Router);
  readonly inbox = inject(TechnicianAlertsService);

  readonly typeLabels = TYPE_LABELS;

  ngOnInit(): void {
    this.inbox.refresh();
  }

  open(alert: TechnicianAlert): void {
    if (!alert.read) {
      this.inbox.markRead(alert.id);
    }
    if (alert.jobId) {
      void this.router.navigate(['/jobs', alert.jobId]);
    } else if (alert.documentId) {
      void this.router.navigate(['/jobs', 'documents']);
    }
  }

  /** Something to tap through to: a job, or their documents. */
  opens(alert: TechnicianAlert): boolean {
    return !!alert.jobId || !!alert.documentId;
  }
}
