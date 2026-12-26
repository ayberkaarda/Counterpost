import { expect, type Page, test } from '@playwright/test';
import { expectAccessible, open } from './console';

/** Every screen with the sample data, each with something that shows that it has loaded. */
const screens: [name: string, visit: (page: Page) => Promise<void>][] = [
  ['accounts', (page) => open(page, '/accounts')],
  ['account', (page) => open(page, '/accounts/CUST-0417')],
  ['payments', (page) => open(page, '/payments?account=CUST-0417')],
  [
    'payment',
    async (page) => {
      await open(page, '/payments?account=CUST-0417&status=CAPTURED');
      await page.getByRole('link', { name: /^pay_/ }).first().click();
      await expect(page.getByText('Sum', { exact: true }).first()).toBeVisible();
    },
  ],
  ['reconciliation', (page) => open(page, '/reconciliation')],
  [
    'run',
    async (page) => {
      await open(page, '/reconciliation');
      await page.getByRole('main').getByRole('link').first().click();
      await expect(page.getByText('Nothing was changed in the ledger.')).toBeVisible();
    },
  ],
  ['missing page', (page) => open(page, '/nothing')],
];

for (const [name, visit] of screens) {
  test(`${name} has no accessibility violations`, async ({ page }) => {
    await visit(page);
    await page.waitForLoadState('networkidle');
    await expect(page.locator('main [aria-busy=true]')).toHaveCount(0);
    await expectAccessible(page);
    // No screen scrolls sideways.
    expect(
      await page.evaluate(() => document.documentElement.scrollWidth - document.body.clientWidth),
    ).toBeLessThanOrEqual(0);
  });
}

test('the dialogs have no accessibility violations', async ({ page }) => {
  await open(page, '/accounts/CUST-0417');
  for (const name of ['Deposit', 'Transfer', 'Authorize payment']) {
    await page.getByRole('button', { name, exact: true }).click();
    await expectAccessible(page);
    await page.getByRole('button', { name: 'Cancel' }).click();
  }
  await page
    .getByRole('button', { name: /^Capture pay_.*EUR$/ })
    .first()
    .click();
  await page.getByLabel('Amount to capture, EUR').fill('1000000');
  await page.keyboard.press('Enter');
  await expect(page.getByText(/Capture that much or less/)).toBeVisible();
  await expectAccessible(page);
});
