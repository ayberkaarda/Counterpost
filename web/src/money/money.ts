import currencies from './currencies.json';

/**
 * Amounts are integers in minor units, as the API sends them. The console formats and reads them but never calculates
 * with them: every number on a screen comes from the ledger.
 */

/** The service's own table. The one in the browser differs from it for HUF, IDR and others. */
const decimals = new Map<string, number>(Object.entries(currencies));

export function decimalsOf(currency: string): number {
  const digits = decimals.get(currency);
  // Guessing here could show or send a hundred times the amount.
  if (digits === undefined) throw new Error(`Unknown currency ${currency}`);
  return digits;
}

/** 125050 EUR becomes "1,250.50". With `signed`, a plus sign is shown too. */
export function formatMinor(minor: number, currency: string, signed = false): string {
  const digits = decimalsOf(currency);
  const text = Math.abs(minor)
    .toString()
    .padStart(digits + 1, '0');
  const whole = text.slice(0, text.length - digits).replace(/\B(?=(\d{3})+$)/g, ',');
  const sign = minor < 0 ? '\u2212' : signed && minor > 0 ? '+' : '';
  return sign + whole + (digits > 0 ? `.${text.slice(-digits)}` : '');
}

/**
 * Reads what a person typed. Returns null if it is not an exact positive amount in this currency. In half of the world a
 * comma stands before the decimals, so "1,250" is not read as 1250: a comma is accepted only where it can mean nothing
 * else, in "1,250.50" or in a currency without decimals.
 */
export function parseAmount(text: string, currency: string): number | null {
  const digits = decimalsOf(currency);
  const match = /^(\d{1,3}(?:,\d{3})+|\d+)(?:\.(\d+))?$/.exec(text.trim());
  if (!match) return null;
  const [, whole = '', fraction = ''] = match;
  if (fraction.length > digits) return null;
  if (whole.includes(',') && fraction.length !== digits) return null;
  const minor = Number(whole.replaceAll(',', '') + fraction.padEnd(digits, '0'));
  return minor > 0 && minor <= 1_000_000_000_000_000 ? minor : null;
}

/** How to write an amount so that it can be read in one way only. */
export function amountHint(currency: string): string {
  const digits = decimalsOf(currency);
  return digits === 0
    ? 'Write an amount like 1250, without decimals.'
    : `Write an amount like 1250.${'0'.repeat(digits)}, with a point before the decimals.`;
}
