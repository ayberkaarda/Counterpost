import { expect, it } from 'vitest';
import { safePath } from './session';

it('returns only to paths of the console', () => {
  expect(safePath('/accounts/CUST-0417?asOf=x')).toBe('/accounts/CUST-0417?asOf=x');
  for (const foreign of [
    'https://evil.test',
    '//evil.test',
    '/\\evil.test',
    'javascript:alert(1)',
    undefined,
    7,
  ]) {
    expect(safePath(foreign)).toBe('/');
  }
});
