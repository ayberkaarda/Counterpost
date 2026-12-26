import { describe, expect, it } from 'vitest';
import { formatMinor, parseAmount } from './money';

describe('formatMinor', () => {
  it.each([
    [125550, 'EUR', '1,255.50'],
    [5, 'EUR', '0.05'],
    [-30000, 'EUR', '\u2212300.00'],
    [125000, 'JPY', '125,000'],
    [1234, 'BHD', '1.234'],
    // Two decimals in ISO 4217 and in the ledger, none in the tables of browsers.
    [10000, 'HUF', '100.00'],
    [1234, 'IQD', '1.234'],
    [1_000_000_000_000_000, 'EUR', '10,000,000,000,000.00'],
    [0, 'EUR', '0.00'],
  ])('%i %s is %s', (minor, currency, text) => {
    expect(formatMinor(minor, currency)).toBe(text);
  });

  it('shows a plus only when asked, and never for zero', () => {
    expect(formatMinor(100, 'EUR', true)).toBe('+1.00');
    expect(formatMinor(0, 'EUR', true)).toBe('0.00');
  });
});

describe('parseAmount', () => {
  it.each([
    ['1255.5', 'EUR', 125550],
    ['1,255.50', 'EUR', 125550],
    [' 0.05 ', 'EUR', 5],
    ['125000', 'JPY', 125000],
    ['100', 'HUF', 10000],
    // 1.1 * 100 is not 110 in floating point.
    ['1.1', 'EUR', 110],
  ])('reads %s %s', (text, currency, minor) => {
    expect(parseAmount(text, currency)).toBe(minor);
  });

  it.each(['', '0', '-5', '1.234', '1,5', '1e3', '12,34.00', 'abc', '99999999999999999'])(
    'refuses "%s"',
    (text) => {
      expect(parseAmount(text, 'EUR')).toBeNull();
    },
  );

  it('refuses decimals that the currency does not have', () => {
    expect(parseAmount('10.5', 'JPY')).toBeNull();
  });
});
