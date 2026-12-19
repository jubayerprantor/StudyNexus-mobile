import { describe, expect, it } from 'vitest';

import {
  CalendarError,
  expandIcsForRange,
  expandIcsForSunSatWeek,
  parseIcs,
} from '../calendar';

describe('calendar RFC-5545 & RRULE engine (mirrors calendar_tests.rs)', () => {
  it('parses and expands UTC, TZID, floating, and all-day events in user timezone', () => {
    const ics = [
      'BEGIN:VCALENDAR',
      'VERSION:2.0',
      'BEGIN:VEVENT',
      'UID:utc-late',
      'SUMMARY:Late Night Study',
      'DTSTART:20261206T030000Z',
      'DTEND:20261206T043000Z',
      'END:VEVENT',
      'BEGIN:VEVENT',
      'UID:tzid-ny',
      'SUMMARY:NY Lecture',
      'DTSTART;TZID=America/New_York:20261205T100000',
      'DTEND;TZID=America/New_York:20261205T110000',
      'END:VEVENT',
      'BEGIN:VEVENT',
      'UID:all-day',
      'SUMMARY:Hackathon',
      'DTSTART;VALUE=DATE:20261205',
      'DTEND;VALUE=DATE:20261206',
      'END:VEVENT',
      'END:VCALENDAR',
    ].join('\r\n');

    // 2026-12-06T03:00Z is 2026-12-05 21:00 CST in America/Chicago (Saturday).
    const anchor = '2026-12-06T03:00:00Z';
    const events = expandIcsForSunSatWeek(ics, anchor, 'America/Chicago');
    expect(events).toHaveLength(3);

    const allDay = events.find((e) => e.uid === 'all-day');
    expect(allDay?.isAllDay).toBe(true);
    expect(allDay?.localDate).toBe('2026-12-05');

    const ny = events.find((e) => e.uid === 'tzid-ny');
    expect(ny?.localDate).toBe('2026-12-05');
    expect(ny?.startTime).toBe('09:00');
    expect(ny?.endTime).toBe('10:00');

    const late = events.find((e) => e.uid === 'utc-late');
    expect(late?.localDate).toBe('2026-12-05');
    expect(late?.startTime).toBe('21:00');
    expect(late?.endTime).toBe('22:30');

    // In UTC, 2026-12-06T03:00Z falls in the NEXT week (Sun Dec 6), while Dec 5 is prior week.
    const utcEvents = expandIcsForSunSatWeek(ics, anchor, 'UTC');
    const utcLate = utcEvents.find((e) => e.uid === 'utc-late');
    expect(utcLate?.localDate).toBe('2026-12-06');
    expect(utcEvents.every((e) => e.uid !== 'all-day')).toBe(true);
  });

  it('expands weekly RRULE across US DST spring-forward and respects EXDATE and folded lines', () => {
    const ics = [
      'BEGIN:VCALENDAR',
      'VERSION:2.0',
      'BEGIN:VEVENT',
      'UID:weekly-class',
      'SUMMARY:Algorithms Lecture\\, Section ',
      ' A',
      'LOCATION:Hall 201',
      'DTSTART;TZID=America/Chicago:20260302T090000',
      'DURATION:PT1H15M',
      'RRULE:FREQ=WEEKLY;BYDAY=MO,WE;COUNT=6',
      'EXDATE;TZID=America/Chicago:20260309T090000',
      'END:VEVENT',
      'END:VCALENDAR',
    ].join('\n');

    // Week spanning 2026-03-08 (US DST spring-forward) through 2026-03-14.
    const events = expandIcsForRange(ics, '2026-03-08', '2026-03-14', 'America/Chicago');
    expect(events).toHaveLength(1);
    expect(events[0].title).toBe('Algorithms Lecture, Section A');
    expect(events[0].location).toBe('Hall 201');
    expect(events[0].localDate).toBe('2026-03-11');
    expect(events[0].startTime).toBe('09:00');
    expect(events[0].endTime).toBe('10:15');
  });

  it('rejects invalid ICS and skips CANCELLED events', () => {
    expect(() => parseIcs('not a calendar')).toThrow(CalendarError);

    const ics = [
      'BEGIN:VCALENDAR',
      'BEGIN:VEVENT',
      'UID:cancelled-ev',
      'SUMMARY:Cancelled',
      'STATUS:CANCELLED',
      'DTSTART:20261205T120000Z',
      'DTEND:20261205T130000Z',
      'END:VEVENT',
      'END:VCALENDAR',
    ].join('\n');

    const events = expandIcsForRange(ics, '2026-12-05', '2026-12-05', 'UTC');
    expect(events).toHaveLength(0);
  });

  it('supports DAILY, MONTHLY, and YEARLY recurrences', () => {
    const dailyIcs = [
      'BEGIN:VCALENDAR',
      'BEGIN:VEVENT',
      'UID:d1',
      'SUMMARY:Daily Standup',
      'DTSTART:20260101T140000Z',
      'DURATION:PT30M',
      'RRULE:FREQ=DAILY;INTERVAL=2;COUNT=4',
      'END:VEVENT',
      'END:VCALENDAR',
    ].join('\n');
    expect(expandIcsForRange(dailyIcs, '2026-01-01', '2026-01-10', 'UTC').map((e) => e.localDate)).toEqual([
      '2026-01-01',
      '2026-01-03',
      '2026-01-05',
      '2026-01-07',
    ]);

    const monthlyIcs = [
      'BEGIN:VCALENDAR',
      'BEGIN:VEVENT',
      'UID:m1',
      'SUMMARY:Monthly Review',
      'DTSTART:20260115T100000Z',
      'DURATION:PT1H',
      'RRULE:FREQ=MONTHLY;COUNT=3',
      'END:VEVENT',
      'END:VCALENDAR',
    ].join('\n');
    expect(expandIcsForRange(monthlyIcs, '2026-01-01', '2026-04-01', 'UTC').map((e) => e.localDate)).toEqual([
      '2026-01-15',
      '2026-02-15',
      '2026-03-15',
    ]);

    const yearlyIcs = [
      'BEGIN:VCALENDAR',
      'BEGIN:VEVENT',
      'UID:y1',
      'SUMMARY:Annual Check',
      'DTSTART;VALUE=DATE:20251220',
      'RRULE:FREQ=YEARLY;COUNT=3',
      'END:VEVENT',
      'END:VCALENDAR',
    ].join('\n');
    expect(expandIcsForRange(yearlyIcs, '2025-01-01', '2027-12-31', 'UTC').map((e) => e.localDate)).toEqual([
      '2025-12-20',
      '2026-12-20',
      '2027-12-20',
    ]);
  });
});
