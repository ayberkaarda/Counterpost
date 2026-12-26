import { randomUUID } from 'node:crypto';
import { expect, test } from '@playwright/test';
import { expectAccessible, expectBalance, open, ownAccount, ownPayment } from './console';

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
  await expectBalance(page, '0.00', null, '0.00');
});

test('voids a hold', async ({ page, request }) => {
  const account = await ownAccount(request);
  const payment = await ownPayment(request, account, 6_000);
  await open(page, `/accounts/${account}`);
  await expectBalance(page, '100.00', '60.00', '40.00');
  await page.getByRole('button', { name: `Void ${payment}` }).click();
  await expectAccessible(page);
  await page.getByRole('button', { name: 'Void 60.00 EUR' }).click();
  await expect(page.getByText('Available again. No entry was needed.')).toBeVisible();
  await expectBalance(page, '100.00', null, '100.00');
});

test('reverses a transaction once', async ({ page, request, isMobile }) => {
  await open(page, `/accounts/${await ownAccount(request)}`);
  if (isMobile) await page.getByRole('button', { name: /^Deposit txn_/ }).click();
  await page.getByRole('button', { name: 'Reverse', exact: true }).click();
  await expectAccessible(page);
  await page.getByRole('button', { name: 'Reverse 100.00 EUR' }).click();
  await expect(page.getByText(/^Reversed 100\.00 EUR, entry #\d+\.$/)).toBeVisible();
  await expectBalance(page, '0.00', null, '0.00');

  // Neither the reversed transaction nor the reversal itself can be reversed.
  await page.getByRole('button', { name: isMobile ? /^Deposit txn_/ : /of Deposit txn_/ }).click();
  await expect(page.getByText(/^Reversed by txn_/)).toBeVisible();
  await expect(page.getByRole('button', { name: 'Reverse', exact: true })).toHaveCount(0);
});

test('keeps an unanswered operation through a new sign in and carries it out once', async ({
  page,
  request,
}) => {
  const account = await ownAccount(request);
  await open(page, `/accounts/${account}`);
  await page.route(
    '**/v1/withdrawals',
    async (route) => {
      // The service carries it out, but the browser never hears about it.
      await route.fetch();
      await route.abort();
    },
    { times: 1 },
  );
  await page.getByRole('button', { name: 'Withdraw', exact: true }).click();
  await page.getByLabel('Amount to withdraw, EUR').fill('25.50');
  await page.getByRole('button', { name: 'Withdraw 25.50 EUR' }).click();
  await expect(page.getByRole('heading', { name: 'No answer yet' })).toBeVisible();
  await expectAccessible(page);
  const key = await page.getByRole('dialog').locator('.mono').innerText();
  await page.getByRole('button', { name: 'Close' }).click();

  // The new balance proves nothing, so the notice stays on every page, also after the token is gone.
  await expectBalance(page, '74.50', null, '74.50');
  const notice = page.getByRole('alert').filter({
    hasText: `It is unknown whether the request to withdraw 25.50 EUR from ${account} went through.`,
  });
  await expect(notice).toBeVisible();
  await expectAccessible(page);
  await page.goto('/reconciliation');
  await expect(page.getByRole('heading', { level: 1, name: 'Reconciliation' })).toBeVisible();
  await expect(notice).toBeVisible();

  await notice.getByRole('button', { name: 'Forget it' }).click();
  await expect(page.getByRole('heading', { name: 'Forget this request?' })).toBeVisible();
  await expectAccessible(page);
  await page.getByRole('button', { name: 'Keep it' }).click();

  const again = page.waitForRequest('**/v1/withdrawals');
  await notice.getByRole('button', { name: 'Send again' }).click();
  expect((await again).headers()['idempotency-key']).toBe(key);
  await expect(page.getByRole('heading', { name: 'It went through' })).toBeVisible();
  await expect(page.getByText('The first attempt had gone through already.')).toBeVisible();
  await expectAccessible(page);
  await page.getByRole('button', { name: 'Close' }).click();
  await expect(notice).toBeHidden();
  await page.goto(`/accounts/${account}`);
  await expectBalance(page, '74.50', null, '74.50');
});

test('lists the entries and the balance of a past time', async ({ page, request, isMobile }) => {
  const account = await ownAccount(request);
  await open(page, `/accounts/${account}`);
  await expectBalance(page, '100.00', null, '100.00');
  await page.getByLabel('As of').selectOption({ index: 1 });
  await expect(page.getByText('There was no entry at this time.')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Deposit', exact: true })).toBeHidden();
  await page.goBack();
  await expect(
    page.getByRole('button', { name: isMobile ? /^Deposit txn_/ : /of Deposit txn_/ }),
  ).toBeVisible();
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
