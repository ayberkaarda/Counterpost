import { describe, expect, it } from 'vitest';
import { amountHint, formatMinor, parseAmount } from './money';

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
    ['125,000', 'JPY', 125000],
    ['1,250.500', 'KWD', 1250500],
    ['1250', 'KWD', 1250000],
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

  // Where a comma stands before the decimals, "1,250" KWD is a thousandth of 1250.
  it.each([
    ['1,250', 'KWD'],
    ['1,250', 'EUR'],
    ['1,250.5', 'EUR'],
    ['1,250.50', 'KWD'],
    ['1,250,000', 'EUR'],
    ['12,50', 'JPY'],
  ])('refuses %s %s, which can be read in two ways', (text, currency) => {
    expect(parseAmount(text, currency)).toBeNull();
  });

  it('reads back what the console writes', () => {
    for (const currency of ['EUR', 'KWD', 'JPY'])
      expect(parseAmount(formatMinor(123456789, currency), currency)).toBe(123456789);
  });

  it('says how to write an amount', () => {
    expect(amountHint('KWD')).toContain('1250.000, with a point');
    expect(amountHint('JPY')).toContain('1250, without decimals');
  });

  it('refuses decimals that the currency does not have', () => {
    expect(parseAmount('10.5', 'JPY')).toBeNull();
  });
});
