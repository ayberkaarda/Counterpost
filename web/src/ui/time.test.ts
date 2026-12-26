import { expect, it } from 'vitest';
import { formatDay, formatTime } from './time';

it('formats times in UTC and names the year only when it is another one', () => {
  const now = new Date('2026-12-26T12:00:00Z');
  expect(formatTime('2026-12-26T01:02:03.456789Z', now)).toBe('26 Dec 01:02:03');
  expect(formatDay('2027-01-02T23:59:59Z', now)).toBe('2 Jan 2027');
  expect(formatDay('2026-09-05', now)).toBe('5 Sep');
});
