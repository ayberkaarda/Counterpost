import type { Mismatch } from '../api/queries';
import { formatMinor } from '../money/money';

export const KIND_WORDS: Record<Mismatch['kind'], string> = {
  AMOUNT_DIFFERS: 'Amount differs',
  CURRENCY_DIFFERS: 'Currency differs',
  MISSING_IN_FILE: 'Not in file',
  MISSING_IN_LEDGER: 'Not in ledger',
  DUPLICATE_LINE: 'Twice in file',
};

/** What the file says about a transaction, short enough for a badge in the statement. */
export function badgeOf({ kind, fileAmount, fileCurrency }: Mismatch): string {
  if (kind === 'MISSING_IN_FILE') return KIND_WORDS.MISSING_IN_FILE;
  if (kind === 'DUPLICATE_LINE') return KIND_WORDS.DUPLICATE_LINE;
  if (fileAmount === null || fileCurrency === null) return KIND_WORDS[kind];
  const amount = formatMinor(fileAmount, fileCurrency);
  return kind === 'CURRENCY_DIFFERS' ? `File says ${amount} ${fileCurrency}` : `File says ${amount}`;
}

export function countOf(count: number, one: string, many = `${one}s`): string {
  return `${count.toLocaleString('en')} ${count === 1 ? one : many}`;
}
