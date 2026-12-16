import { DatePipe, DecimalPipe } from '@angular/common';
import { Component, inject, signal, ChangeDetectionStrategy } from '@angular/core';

import { TechnicianApiService } from '../technician-api.service';
import { MyWeek as MyWeekFigures, MyWeekPeriod, MyWeekPeriodKey } from '../technician.models';

const PERIOD_LABELS: Readonly<Record<MyWeekPeriodKey, string>> = {
  THIS_WEEK: 'This week',
  LAST_WEEK: 'Last week',
  THIS_MONTH: 'This month',
};

/**
 * The technician's own figures (#91): jobs, hours on site, travel and distance for this week,
 * last week and this month, counted exactly as the controller's report counts them; and the
 * track record their place in the dispatch list is partly built on.
 */
@Component({
  selector: 'app-my-week',
  imports: [DatePipe, DecimalPipe],
  templateUrl: './my-week.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './my-week.scss',
})
export class MyWeek {
  private readonly api = inject(TechnicianApiService);

  readonly labels = PERIOD_LABELS;
  readonly week = signal<MyWeekFigures | null>(null);
  readonly loading = signal(false);
  readonly loadFailed = signal(false);

  constructor() {
    this.load();
  }

  load(): void {
    this.loading.set(true);
    this.loadFailed.set(false);
    this.api.myWeek().subscribe({
      next: (week) => {
        this.week.set(week);
        this.loading.set(false);
      },
      error: () => {
        this.loading.set(false);
        this.loadFailed.set(true);
      },
    });
  }

  /** "6.5 h", or a dash when no job had the figure. */
  hours(value: number | null): string {
    return value === null ? '—' : `${value} h`;
  }

  km(value: number | null): string {
    return value === null ? '—' : `${value} km`;
  }

  /** A period of one day (the 1st of the month, or a Monday) shows one date, not a range. */
  sameDay(period: MyWeekPeriod): boolean {
    return period.from === period.to;
  }
}
