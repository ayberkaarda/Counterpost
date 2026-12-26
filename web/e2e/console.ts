import { randomUUID } from 'node:crypto';
import AxeBuilder from '@axe-core/playwright';
import { type APIRequestContext, expect, type Page } from '@playwright/test';

/** Signs in on the way to a page. */
export async function open(page: Page, path: string, user: 'operator' | 'auditor' = 'operator') {
  await page.goto(path);
  await page.getByLabel('Username or email').fill(user);
  await page.getByRole('textbox', { name: 'Password' }).fill(user);
  await page.getByRole('button', { name: 'Sign In' }).click();
  await expect(page.getByRole('banner').getByText(user)).toBeVisible();
}

/** Calls the service as the sample client that the identity provider knows. */
async function post(request: APIRequestContext, path: string, data: object): Promise<{ id: string }> {
  const config = (await (await request.get('/config.json')).json()) as { issuer: string };
  const token = await request.post(`${config.issuer}/protocol/openid-connect/token`, {
    form: {
      grant_type: 'client_credentials',
      client_id: 'demo-service',
      client_secret: 'demo-service-secret',
    },
  });
  const { access_token } = (await token.json()) as { access_token: string };
  const answer = await request.post(path, {
    headers: { Authorization: `Bearer ${access_token}`, 'Idempotency-Key': randomUUID() },
    data,
  });
  expect(answer.status(), await answer.text()).toBe(201);
  return (await answer.json()) as { id: string };
}

/** Opens an account with 100.00 EUR for one test, so that tests share nothing and can run again. */
export async function ownAccount(request: APIRequestContext) {
  const id = `E2E-${randomUUID().slice(0, 13).toUpperCase()}`;
  await post(request, '/v1/accounts', { id, name: 'End-to-end test', currency: 'EUR' });
  await post(request, '/v1/deposits', { accountId: id, amount: 10_000, currency: 'EUR' });
  return id;
}

export async function ownPayment(request: APIRequestContext, payer: string, amount: number) {
  const payee = await ownAccount(request);
  const data = { payerAccountId: payer, payeeAccountId: payee, amount, currency: 'EUR' };
  return (await post(request, '/v1/payments', data)).id;
}

/** The three figures of the balance block. Each is compared as a whole, because "100.00" contains "0.00". */
export async function expectBalance(page: Page, posted: string, held: string | null, available: string) {
  const block = page.getByRole('region', { name: /^Posted balance/ });
  await expect(block.locator('.balance-figure')).toHaveText(available);
  await expect(block.locator('.balance-head strong')).toHaveText(posted);
  // The payments share the held area by their amounts. Its sum is in the sentence below.
  await expect(page.getByText(/^(\S+ is|Nothing is) on hold/)).toHaveText(
    held === null ? /^Nothing is on hold/ : new RegExp(`^${held.replace('.', '\\.')} is on hold`),
  );
}

export async function expectAccessible(page: Page) {
  // The colours of a dialog are measured after it has faded in. An animation can also end by being cancelled.
  await page.evaluate(() =>
    Promise.allSettled(document.getAnimations().map((animation) => animation.finished)),
  );
  const { violations } = await new AxeBuilder({ page }).analyze();
  expect(violations.map(({ id, nodes }) => `${id}: ${nodes.map((node) => node.html).join('\n')}`)).toEqual(
    [],
  );
}
