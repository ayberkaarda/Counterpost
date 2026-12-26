import { expect, test } from '@playwright/test';
import { open } from './console';

test('names every bad line of a settlement file and compares nothing', async ({ page }) => {
  await open(page, '/reconciliation');
  await page.getByRole('button', { name: 'Compare a settlement file' }).click();
  await page.getByLabel('Settlement file, CSV').setInputFiles({
    name: 'settlement.csv',
    mimeType: 'text/csv',
    buffer: Buffer.from(
      'line_id,transaction_id,amount,currency\nSTL-1,txn_A,12.50,EUR\nSTL-2,txn_B,100,EUR\nSTL-3,txn_C,100,XXY\n',
    ),
  });
  await page.getByRole('button', { name: 'Compare', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'Not compared' })).toBeVisible();
  await expect(page.getByRole('alert')).toContainText('Nothing was compared or stored.');
  await expect(page.getByRole('listitem').filter({ hasText: /^Line \d+:/ })).toHaveText([
    /^Line 2:/,
    /^Line 4:/,
  ]);

  await page.getByRole('button', { name: 'Change it' }).click();
  await expect(page.getByText('settlement.csv').first()).toBeVisible();
});
