import { expect, test } from '@playwright/test';

test('signs in, survives a reload and keeps no token in the browser storage', async ({ page }) => {
  await page.goto('/');
  await page.getByLabel('Username or email').fill('auditor');
  await page.getByRole('textbox', { name: 'Password' }).fill('auditor');
  await page.getByRole('button', { name: 'Sign In' }).click();
  await expect(page.getByText('auditor')).toBeVisible();
  await page.reload();
  await expect(page.getByText('auditor')).toBeVisible();
  const stored = await page.evaluate(() => JSON.stringify({ ...localStorage, ...sessionStorage }));
  expect(stored).not.toContain('access_token');
});
