import { expect, test } from '@playwright/test';
import { expectAccessible, open } from './console';

test('names every bad line of a settlement file and compares nothing', async ({ page }) => {
  await open(page, '/reconciliation');
  await page.getByRole('button', { name: 'Compare a settlement file' }).click();
  await expectAccessible(page);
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

  await expectAccessible(page);

  await page.getByRole('button', { name: 'Change it' }).click();
  await expect(page.getByText('settlement.csv').first()).toBeVisible();
});

test('compares a valid file and shows what differs', async ({ page }) => {
  await open(page, '/reconciliation');
  await page.getByRole('button', { name: 'Compare a settlement file' }).click();
  // A day long before the sample data, whose own run stays the latest of its day. The account page shows the latest
  // run of all days, so on a stack that is kept it shows this one from now on.
  await page.getByLabel('Day, UTC').fill('2020-02-29');
  await page.getByLabel('Settlement file, CSV').setInputFiles({
    name: 'settlement.csv',
    mimeType: 'text/csv',
    buffer: Buffer.from('line_id,transaction_id,amount,currency\nSTL-1,txn_NOWHERE,1250,EUR\n'),
  });
  await page.getByRole('button', { name: 'Compare', exact: true }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Settlement file, 29 Feb 2020' })).toBeVisible();
  await expect(page.getByText('Nothing was changed in the ledger.')).toBeVisible();
  await expect(page.getByText('Not in ledger')).toBeVisible();
  await expect(page.getByText('12.50').first()).toBeVisible();
});
