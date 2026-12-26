import { expect, it } from 'vitest';
import type { Mismatch } from '../api/queries';
import { badgeOf, countOf } from './words';

const mismatch: Mismatch = {
  kind: 'AMOUNT_DIFFERS',
  lineId: 'STL-0007',
  transactionId: 'txn_ZP4PEPNBWWM86VMQ',
  accountId: 'CUST-0417',
  ledgerAmount: 25000,
  ledgerCurrency: 'EUR',
  fileAmount: 20500,
  fileCurrency: 'EUR',
  difference: 4500,
};

it('says what the file says', () => {
  expect(badgeOf(mismatch)).toBe('File says 205.00');
  expect(badgeOf({ ...mismatch, kind: 'CURRENCY_DIFFERS', fileCurrency: 'JPY', difference: null })).toBe(
    'File says 20,500 JPY',
  );
  expect(badgeOf({ ...mismatch, kind: 'MISSING_IN_FILE', lineId: null, fileAmount: null })).toBe(
    'Not in file',
  );
  expect(badgeOf({ ...mismatch, kind: 'DUPLICATE_LINE', ledgerAmount: null })).toBe('Twice in file');
});

it('counts one and many', () => {
  expect([0, 1, 1284].map((count) => countOf(count, 'line'))).toEqual(['0 lines', '1 line', '1,284 lines']);
});
