import { expect, test } from '@playwright/test';
import { expectBalance, open, ownAccount, ownPayment } from './console';

test('reads an account of the sample data', async ({ page, isMobile }) => {
  await open(page, '/');
  await page.getByRole('link', { name: 'Tomas Vrba' }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'CUST-0417' })).toBeVisible();
  await expect(page).toHaveTitle('CUST-0417, counterpost');
  await expectBalance(page, '1,596.90', '341.40', '1,255.50');

  // The settlement file has another amount for one deposit, and the statement says so where it stands.
  await expect(page.getByText('File says 205.00').first()).toBeVisible();
  await (
    isMobile
      ? page.getByRole('button', { name: /File says 205\.00/ })
      : page.getByRole('row').filter({ hasText: 'File says 205.00' }).getByRole('button')
  ).click();
  await expect(page.getByText('The settlement file says 205.00.')).toBeVisible();
  await expect(page.getByText('Sum of both entries')).toBeVisible();
});

test('deposits through the dialog', async ({ page, request }) => {
  await open(page, `/accounts/${await ownAccount(request)}`);
  const opener = page.getByRole('button', { name: 'Deposit', exact: true });
  await opener.click();
  await expect(page.getByRole('button', { name: 'Cancel' })).toBeFocused();
  await page.keyboard.press('Escape');
  await expect(page.getByRole('dialog')).toBeHidden();
  await expect(opener).toBeFocused();

  await opener.click();
  await page.getByLabel('Amount to deposit, EUR').fill('25.50');
  await page.getByRole('button', { name: 'Deposit 25.50 EUR' }).click();
  await expect(page.getByText(/^Deposited 25\.50 EUR, entry #\d+\.$/)).toBeVisible();
  await expectBalance(page, '125.50', null, '125.50');
});

test('moves the money once when the first answer is lost', async ({ page, request }) => {
  await open(page, `/accounts/${await ownAccount(request)}`);
  await page.route(
    '**/v1/deposits',
    async (route) => {
      // The service carries it out, but the browser never hears about it.
      await route.fetch();
      await route.abort();
    },
    { times: 1 },
  );
  await page.getByRole('button', { name: 'Deposit', exact: true }).click();
  await page.getByLabel('Amount to deposit, EUR').fill('25.50');
  await page.getByRole('button', { name: 'Deposit 25.50 EUR' }).click();
  await expect(page.getByRole('heading', { name: 'No answer yet' })).toBeVisible();

  // Closing it loses nothing: the same button leads back to the same request.
  await page.keyboard.press('Escape');
  await expect(page.getByRole('dialog')).toBeHidden();
  await page.getByRole('button', { name: 'Deposit', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'No answer yet' })).toBeVisible();
  await page.getByRole('dialog').getByRole('button', { name: 'Send again' }).click();
  await expect(page.getByText(/Sent twice, moved once\.$/)).toBeVisible();
  await expectBalance(page, '125.50', null, '125.50');
});

test('captures a part of a hold and refunds a part of the capture', async ({ page, request }) => {
  const account = await ownAccount(request);
  const payment = await ownPayment(request, account, 6_000);
  await open(page, `/accounts/${account}`);
  await expectBalance(page, '100.00', '60.00', '40.00');
  await page.getByRole('button', { name: `Capture ${payment}` }).click();
  await page.getByLabel('Amount to capture, EUR').fill('45');
  await page.getByRole('button', { name: 'Capture 45.00 EUR' }).click();
  await expect(page.getByText('The rest of 60.00 is available again.')).toBeVisible();
  await expectBalance(page, '55.00', null, '55.00');

  await page.getByRole('link', { name: payment }).first().click();
  await page.getByRole('button', { name: 'Refund' }).click();
  await page.getByLabel('Amount to refund, EUR').fill('5');
  await page.getByRole('button', { name: 'Refund 5.00 EUR' }).click();
  await expect(page.getByRole('heading', { level: 2, name: 'Refund' })).toBeVisible();
  await expect(page.getByText('Net paid')).toContainText('40.00');
});

test('shows an auditor everything and offers nothing to do', async ({ page, request }) => {
  const account = await ownAccount(request);
  const payment = await ownPayment(request, account, 6_000);
  await open(page, `/accounts/${account}`, 'auditor');
  await expect(page.getByRole('link', { name: payment })).toBeVisible();
  await expect(
    page
      .getByRole('main')
      .getByRole('button', { name: /^(Deposit|Withdraw|Transfer|Authorize|Capture|Void)$/ }),
  ).toHaveCount(0);
  await expect(page.getByRole('button', { name: new RegExp(payment) })).toHaveCount(0);
  await page.getByRole('link', { name: payment }).click();
  await expect(page.getByRole('heading', { level: 2, name: 'Authorize' })).toBeVisible();
  await expect(page.getByRole('main').getByRole('button')).toHaveCount(0);
});
