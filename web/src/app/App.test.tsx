import { fireEvent, render, screen, within } from '@testing-library/react';
import { userEvent } from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterAll, afterEach, beforeAll, expect, it } from 'vitest';
import { createApi } from '../api/client';
import type { Session } from '../auth/session';
import { deposit, hold, problem, service } from '../test/service';
import { App } from './App';

beforeAll(() => {
  service.listen();
});
afterEach(() => {
  service.resetHandlers();
});
afterAll(() => {
  service.close();
});

/** Opens a page of the console as somebody who may do everything, or only read. */
function open(path: string, mayWrite = true) {
  window.history.replaceState(null, '', path);
  const session: Session = {
    name: mayWrite ? 'operator' : 'auditor',
    can: (scope) => mayWrite || scope === 'ledger:read',
    token: () => Promise.resolve('token'),
    signIn: () => Promise.resolve(),
    signOut: () => Promise.resolve(),
  };
  render(<App value={{ api: createApi(session), session, sampleData: false }} />);
  return userEvent.setup();
}

const noAnswer = () => HttpResponse.error();

/** Answers captures one after the other and remembers what was sent. */
function captures(...answers: (() => Response)[]) {
  const sent: { key: string | null; body: unknown }[] = [];
  service.use(
    http.post('*/v1/payments/:id/captures', async ({ request }) => {
      sent.push({ key: request.headers.get('Idempotency-Key'), body: await request.json() });
      return (answers[sent.length - 1] ?? noAnswer)();
    }),
  );
  return sent;
}

/** What a browser sends to an open dialog for the Escape key. */
const escape = () => fireEvent(screen.getByRole('dialog'), new Event('cancel', { cancelable: true }));
const button = (name: string | RegExp) => screen.findByRole('button', { name });
const captured = { ...hold, status: 'CAPTURED', captured: 15_000, refundable: 15_000 };

it('starts on Cancel, closes with Escape and gives the focus back', async () => {
  const user = open('/accounts/CUST-0417');
  const opener = await button(/^Capture pay_HOLD/);
  await user.click(opener);
  expect(await button('Cancel')).toHaveFocus();
  escape();
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  expect(opener).toHaveFocus();
});

it('sends nothing until the amount is right', async () => {
  const sent = captures(() => HttpResponse.json(captured, { status: 201 }));
  const user = open('/accounts/CUST-0417');
  await user.click(await button(/^Capture pay_HOLD/));
  const amount = screen.getByLabelText('Amount to capture, EUR');
  for (const [text, complaint] of [
    ['210.01', /The hold is 210\.00/],
    ['10.005', /Enter an amount like/],
    ['0', /Enter an amount like/],
  ] as const) {
    await user.clear(amount);
    await user.type(amount, `${text}{Enter}`);
    expect(await screen.findByText(complaint)).toBeInTheDocument();
    expect(amount).toBeInvalid();
  }
  expect(sent).toEqual([]);

  await user.clear(amount);
  await user.type(amount, '150');
  expect(screen.getByText(/150\.00 goes to CUST-2310/)).toBeInTheDocument();
  await user.click(await button(/^Capture 150\.00 EUR/));
  expect(await screen.findByText('The rest of 210.00 is available again.')).toBeInTheDocument();
  expect(sent.map(({ body }) => body)).toEqual([{ amount: 15_000 }]);
});

it('stays open after a lost answer and repeats the same request', async () => {
  const sent = captures(noAnswer, () =>
    HttpResponse.json(captured, { status: 201, headers: { 'Idempotency-Replayed': 'true' } }),
  );
  const user = open('/accounts/CUST-0417');
  await user.click(await button(/^Capture pay_HOLD/));
  await user.click(await button(/^Capture 210\.00 EUR/));
  expect(await screen.findByRole('heading', { name: 'No answer yet' })).toBeInTheDocument();

  escape();
  await user.click(await button('Leave'));
  expect(screen.getByRole('heading', { name: 'Leave without an answer?' })).toBeInTheDocument();
  await user.click(await button('Go back'));

  const dialog = within(screen.getByRole('dialog'));
  expect(dialog.getByText(sent[0]?.key ?? 'no key')).toBeInTheDocument();
  await user.click(await button('Send again'));
  expect(await screen.findByText('Sent twice, moved once.')).toBeInTheDocument();
  expect(sent).toHaveLength(2);
  expect(sent[1]).toEqual(sent[0]);
});

it('does not leave the page while an answer is missing', async () => {
  captures(noAnswer);
  const user = open('/accounts');
  await user.click(await screen.findByRole('link', { name: 'Tomas Vrba' }));
  await user.click(await button(/^Capture pay_HOLD/));
  await user.click(await button(/^Capture 210\.00 EUR/));
  await screen.findByRole('heading', { name: 'No answer yet' });
  window.history.back();
  expect(await screen.findByRole('heading', { name: 'Leave without an answer?' })).toBeInTheDocument();
  await user.click(await button('Leave'));
  expect(await screen.findByRole('heading', { name: 'Accounts' })).toBeInTheDocument();
});

it('says in words why the service refused', async () => {
  captures(() => problem(422, 'payment_not_authorized', 'Payment pay_HOLD is VOIDED.'));
  const user = open('/accounts/CUST-0417');
  await user.click(await button(/^Capture pay_HOLD/));
  await user.click(await button(/^Capture 210\.00 EUR/));
  expect(await screen.findByRole('heading', { name: 'Not captured' })).toBeInTheDocument();
  expect(screen.getByRole('alert')).toHaveTextContent('The hold is no longer open');
  await user.click(await button('Close'));
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
});

it('offers no action to somebody who may only read', async () => {
  open('/accounts/CUST-0417', false);
  expect(await screen.findByRole('link', { name: hold.id })).toBeInTheDocument();
  expect(await screen.findByText('Sum of both entries')).toBeInTheDocument();
  for (const name of [
    /^Capture/,
    /^Void/,
    'Deposit',
    'Withdraw',
    'Transfer',
    'Authorize payment',
    'Reverse',
  ]) {
    expect(screen.queryByRole('button', { name })).not.toBeInTheDocument();
  }
});

it('offers a reversal only for what can be reversed', async () => {
  const user = open('/accounts/CUST-0417');
  expect(await button('Reverse')).toBeEnabled();
  service.use(
    http.post('*/v1/transactions/:id/reversals', () => problem(409, 'already_reversed', 'It was reversed.')),
    http.get('*/v1/transactions/:id', () => HttpResponse.json({ ...deposit, reversedBy: 'txn_OTHER' })),
  );
  await user.click(await button('Reverse'));
  await user.click(await button(/^Reverse 1,000\.00 EUR/));
  expect(await screen.findByRole('heading', { name: 'Not reversed' })).toBeInTheDocument();
  await user.click(await button('Close'));
  expect(await screen.findByText(/txn_OTHER/)).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Reverse' })).not.toBeInTheDocument();
});

it('keeps the page and offers a sign in when the session has ended', async () => {
  service.use(http.get('*/v1/accounts/:id', () => problem(401, 'unauthenticated')));
  open('/accounts/CUST-0417');
  expect(await screen.findByText(/session has ended/i)).toBeInTheDocument();
  expect(await button('Sign in')).toBeEnabled();
});

it('tells an account that does not exist from one that cannot be loaded', async () => {
  service.use(http.get('*/v1/accounts/:id', () => problem(404, 'not_found')));
  open('/accounts/CUST-9999');
  expect(await screen.findByRole('heading', { name: 'Not found' })).toBeInTheDocument();
  expect(screen.getByText(/no account CUST-9999/)).toBeInTheDocument();
});
