import { Injectable, computed, inject, signal } from '@angular/core';
import { Observable, interval, merge, startWith, switchMap, catchError, EMPTY, tap } from 'rxjs';

import { RealtimeService } from '../../../core/realtime/realtime.service';
import { TechnicianApiService } from '../technician-api.service';
import { TechnicianAlerts } from '../technician.models';

/** Re-read now and then even without the socket, so a missed nudge is caught up. */
const POLL_INTERVAL_MS = 60_000;

/**
 * The technician's alerts (#93): what the rail's unread count and the Alerts screen show. Read
 * on a slow poll, and at once whenever the server says there is a new one.
 */
@Injectable({ providedIn: 'root' })
export class TechnicianAlertsService {
  private readonly api = inject(TechnicianApiService);
  private readonly realtime = inject(RealtimeService);

  readonly state = signal<TechnicianAlerts | null>(null);
  readonly unread = computed(() => this.state()?.unread ?? 0);

  /** Keeps the alerts current while subscribed: the shell subscribes for as long as it is open. */
  watch(): Observable<unknown> {
    return merge(interval(POLL_INTERVAL_MS), this.realtime.on('ALERT')).pipe(
      startWith(0),
      switchMap(() => this.load()),
    );
  }

  refresh(): void {
    this.load().subscribe();
  }

  markRead(alertId: string): void {
    this.update(this.api.markAlertRead(alertId));
  }

  markAllRead(): void {
    this.update(this.api.markAllAlertsRead());
  }

  private load(): Observable<TechnicianAlerts> {
    return this.api.alerts().pipe(
      tap((alerts) => this.state.set(alerts)),
      // A count that can't be read keeps the last one; the next poll tries again.
      catchError(() => EMPTY),
    );
  }

  private update(call: Observable<TechnicianAlerts>): void {
    call.pipe(catchError(() => EMPTY)).subscribe((alerts) => this.state.set(alerts));
  }
}
