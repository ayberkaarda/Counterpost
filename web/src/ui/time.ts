/** Every time in the console is UTC, like the ledger. */
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

/** "26 Dec", with the year when it is not the current one. */
export function formatDay(value: string | number, now = new Date()): string {
  const date = new Date(value);
  const day = `${date.getUTCDate()} ${MONTHS[date.getUTCMonth()] ?? ''}`;
  return date.getUTCFullYear() === now.getUTCFullYear() ? day : `${day} ${date.getUTCFullYear()}`;
}

/** "10:48:00" */
export function formatClock(value: string | number): string {
  return new Date(value).toISOString().slice(11, 19);
}

/** "26 Dec 10:48:00" */
export function formatTime(value: string | number, now = new Date()): string {
  return `${formatDay(value, now)} ${formatClock(value)}`;
}

/** The UTC day of a time as "2026-12-26". */
export function dayOf(value: string | number | Date): string {
  return new Date(value).toISOString().slice(0, 10);
}
