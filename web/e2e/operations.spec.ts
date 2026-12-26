import { randomUUID } from 'node:crypto';
import { expect, test } from '@playwright/test';
import { available, expectAccessible, open, ownAccount, ownPayment } from './console';

test('opens an account', async ({ page }) => {
  const id = `E2E-${randomUUID().slice(0, 13).toUpperCase()}`;
  await open(page, '/accounts');
  await page.getByRole('button', { name: 'Open an account' }).click();
  await page.getByRole('button', { name: 'Open', exact: true }).click();
  await expect(page.getByText('Enter a name.')).toBeVisible();
  await expectAccessible(page);

  await page.getByLabel('Name').fill('End-to-end test');
  await page.getByLabel('Account ID').fill(id.toLowerCase());
  await page.getByRole('button', { name: `Open ${id}` }).click();
  await expect(page.getByRole('heading', { level: 1, name: id })).toBeVisible();
  await expect(page.getByText(`Opened ${id}.`)).toBeVisible();
  await expect(available(page)).toContainText('0.00');
});

test('voids a hold', async ({ page, request }) => {
  const account = await ownAccount(request);
  const payment = await ownPayment(request, account, 6_000);
  await open(page, `/accounts/${account}`);
  await page.getByRole('button', { name: `Void ${payment}` }).click();
  await expectAccessible(page);
  await page.getByRole('button', { name: 'Void 60.00 EUR' }).click();
  await expect(page.getByText('Available again. No entry was needed.')).toBeVisible();
  await expect(page.getByText('Nothing is on hold.')).toBeVisible();
});

test('reverses a transaction once', async ({ page, request, isMobile }) => {
  await open(page, `/accounts/${await ownAccount(request)}`);
  if (isMobile) await page.getByRole('button', { name: /^Deposit txn_/ }).click();
  await page.getByRole('button', { name: 'Reverse', exact: true }).click();
  await expectAccessible(page);
  await page.getByRole('button', { name: 'Reverse 100.00 EUR' }).click();
  await expect(page.getByText(/^Reversed 100\.00 EUR, entry #\d+\.$/)).toBeVisible();
  await expect(available(page)).toContainText('0.00');

  // Neither the reversed transaction nor the reversal itself can be reversed.
  await page.getByRole('button', { name: isMobile ? /^Deposit txn_/ : /of Deposit txn_/ }).click();
  await expect(page.getByText(/^Reversed by txn_/)).toBeVisible();
  await expect(page.getByRole('button', { name: 'Reverse', exact: true })).toHaveCount(0);
});

test('says that the outcome is unknown after a dialog was left without an answer', async ({
  page,
  request,
}) => {
  await open(page, `/accounts/${await ownAccount(request)}`);
  await page.route('**/v1/withdrawals', (route) => route.abort());
  await page.getByRole('button', { name: 'Withdraw', exact: true }).click();
  await page.getByLabel('Amount to withdraw, EUR').fill('25.50');
  await page.getByRole('button', { name: 'Withdraw 25.50 EUR' }).click();
  await expect(page.getByRole('heading', { name: 'No answer yet' })).toBeVisible();
  await expectAccessible(page);
  await page.getByRole('button', { name: 'Leave' }).click();
  await expectAccessible(page);

  // No new numbers can be read, so the old ones must not look current.
  await page.route('**/v1/accounts/**', (route) => route.abort());
  await page.getByRole('button', { name: 'Leave' }).click();
  const unknown = page
    .getByRole('alert')
    .filter({ hasText: 'the request to withdraw 25.50 EUR went through' });
  await expect(unknown).toContainText('These numbers are older.');
  await expect(page.getByText(/^Could not refresh\. Numbers are from \d\d:\d\d:\d\d UTC\.$/)).toBeVisible({
    timeout: 10_000,
  });
  await expectAccessible(page);

  await page.unroute('**/v1/accounts/**');
  await page.getByRole('button', { name: 'Try again' }).click();
  await expect(unknown).toContainText('check the statement before you do it again.');
  await expect(page.getByText('Could not refresh.')).toBeHidden();
  await page.getByRole('button', { name: 'Got it' }).click();
  await expect(unknown).toBeHidden();
});

test('explains a refused refund', async ({ page, request }) => {
  const payment = await ownPayment(request, await ownAccount(request), 6_000);
  await open(page, `/payments/${payment}`);
  await page.getByRole('button', { name: 'Capture' }).click();
  await page.getByRole('button', { name: 'Capture 60.00 EUR' }).click();
  await expect(page.getByText(/^Captured 60\.00 EUR/)).toBeVisible();

  await page.getByRole('button', { name: 'Refund up to 60.00' }).click();
  await page.getByLabel('Amount to refund, EUR').fill('20');
  await expectAccessible(page);
  await page.route(
    '**/refunds',
    (route) =>
      route.fulfill({
        status: 422,
        contentType: 'application/problem+json',
        json: { status: 422, code: 'amount_exceeds_capture', title: 'Rejected', detail: 'Rejected' },
      }),
    { times: 1 },
  );
  await page.getByRole('button', { name: 'Refund 20.00 EUR' }).click();
  await expect(page.getByRole('heading', { name: 'Not refunded' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Close' })).toBeFocused();
  await expectAccessible(page);
});
