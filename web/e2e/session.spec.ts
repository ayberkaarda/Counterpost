import { expect, test } from '@playwright/test';
import { open } from './console';

test('signs in, survives a reload and keeps no token in the browser storage', async ({ page }) => {
  await open(page, '/payments', 'auditor');
  await expect(page).toHaveURL(/\/payments$/);
  await page.reload();
  await expect(page.getByRole('banner').getByText('auditor')).toBeVisible();
  const stored = await page.evaluate(() => JSON.stringify([localStorage, sessionStorage]));
  expect(stored).not.toContain('access_token');
});

test('signs out', async ({ page }) => {
  await open(page, '/');
  await page.getByRole('button', { name: 'Sign out' }).click();
  await expect(page.getByLabel('Username or email')).toBeVisible();
});
