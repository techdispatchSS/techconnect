import { provideZonelessChangeDetection } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';

import { TechnicianApiService } from '../technician-api.service';
import { MyWeek as MyWeekFigures, MyWeekPeriod } from '../technician.models';
import { MyWeek } from './my-week';

function period(over: Partial<MyWeekPeriod>): MyWeekPeriod {
  return {
    key: 'THIS_WEEK',
    from: '2026-12-07',
    to: '2026-12-08',
    offers: 3,
    accepted: 2,
    jobs: 2,
    jobsClosed: 1,
    onSiteHours: 3.5,
    travelHours: 1.2,
    distanceKm: 48.6,
    ...over,
  };
}

const WEEK: MyWeekFigures = {
  zone: 'Africa/Johannesburg',
  periods: [
    period({}),
    period({
      key: 'LAST_WEEK',
      from: '2026-11-30',
      to: '2026-12-06',
      jobs: 0,
      jobsClosed: 0,
      offers: 0,
      accepted: 0,
      onSiteHours: null,
      travelHours: null,
      distanceKm: null,
    }),
    period({ key: 'THIS_MONTH', from: '2026-12-01', jobs: 4 }),
  ],
  trackRecord: {
    days: 90,
    offersSettled: 2,
    offersAccepted: 2,
    acceptancePercent: null,
    minOffersToJudge: 3,
    jobsClosed: 1,
    points: 6,
    maxPoints: 15,
  },
};

describe('MyWeek', () => {
  let myWeek: ReturnType<typeof vi.fn>;

  function setup(): ComponentFixture<MyWeek> {
    TestBed.configureTestingModule({
      imports: [MyWeek],
      providers: [
        provideZonelessChangeDetection(),
        { provide: TechnicianApiService, useValue: { myWeek } },
      ],
    });
    const fixture = TestBed.createComponent(MyWeek);
    fixture.detectChanges();
    return fixture;
  }

  function text(fixture: ComponentFixture<MyWeek>): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  it('shows this week, last week and this month, with a dash for what was not measured', () => {
    myWeek = vi.fn(() => of(WEEK));
    const fixture = setup();
    const cards = [...(fixture.nativeElement as HTMLElement).querySelectorAll('.mw-period')];

    expect(cards.map((c) => c.querySelector('.mw-period-title')!.textContent!.trim())).toEqual([
      'This week',
      'Last week',
      'This month',
    ]);
    expect(cards[0].textContent).toContain('3.5 h');
    expect(cards[0].textContent).toContain('48.6 km');
    expect(cards[0].textContent).toContain('2 of 3');
    expect(cards[1].textContent).toContain('—');
    expect(cards[2].textContent).toContain('4');
  });

  it('shows the track record, and says acceptance is not judged yet', () => {
    myWeek = vi.fn(() => of(WEEK));
    const fixture = setup();

    expect(text(fixture)).toContain('6 of 15 points');
    expect(text(fixture)).toContain("Offers count once you've answered 3");
  });

  it('shows the acceptance rate once there are enough offers', () => {
    myWeek = vi.fn(() =>
      of({
        ...WEEK,
        trackRecord: {
          ...WEEK.trackRecord,
          offersSettled: 4,
          offersAccepted: 3,
          acceptancePercent: 75,
        },
      }),
    );
    const fixture = setup();

    expect(text(fixture).replace(/\s+/g, ' ')).toContain('3 of 4 (75%)');
    expect(text(fixture)).not.toContain('Offers count once');
  });

  it('offers to try again when the figures could not be loaded', () => {
    myWeek = vi.fn(() => throwError(() => new Error('offline')));
    const fixture = setup();
    expect(text(fixture)).toContain("Couldn't load your figures.");

    myWeek.mockReturnValue(of(WEEK));
    ((fixture.nativeElement as HTMLElement).querySelector('button') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(text(fixture)).toContain('This week');
  });
});
