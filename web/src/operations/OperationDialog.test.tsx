import { act, screen, waitFor, within } from '@testing-library/react';
import { delay, http, HttpResponse } from 'msw';
import { expect, it, vi } from 'vitest';
import { answersTo, button, escape, noAnswer, open } from '../test/console';
import { account, deposit, page, problem, service } from '../test/service';

const withdrawn = {
  ...deposit,
  kind: 'WITHDRAWAL',
  entries: deposit.entries.map((entry) => ({ ...entry, amount: -Math.sign(entry.amount) * 50_000 })),
};

it('speaks about what was sent, whatever the page behind learns meanwhile', async () => {
  let available = account.available;
  service.use(http.get('*/v1/accounts/:id', () => HttpResponse.json({ ...account, available })));
  answersTo('/v1/withdrawals', noAnswer, async () => {
    await delay(100);
    return HttpResponse.json(withdrawn, { status: 201 });
  });
  const user = open('/accounts/CUST-0417');
  await user.click(await button('Withdraw'));
  await user.type(screen.getByLabelText('Amount to withdraw, EUR'), '500');
  // The withdrawal goes through, so less than its amount is available when the page asks again.
  available = 29_000;
  await user.click(await button(/^Withdraw 500\.00 EUR/));
  expect(
    await screen.findByText(/The request to withdraw 500\.00 EUR from CUST-0417 was sent/),
  ).toBeInTheDocument();
  expect(await screen.findByText('290.00')).toBeInTheDocument();

  const dialog = within(screen.getByRole('dialog'));
  expect(dialog.getByRole('alert')).toHaveTextContent('withdraw 500.00 EUR');
  const again = dialog.getByRole('button', { name: /^Send again/ });
  await user.click(again);
  expect(again).toHaveAttribute('aria-busy', 'true');
  expect(dialog.getByRole('alert')).toHaveTextContent('withdraw 500.00 EUR');
  expect(dialog.queryByText(/Nothing is sent/)).not.toBeInTheDocument();
  expect(await screen.findByText(/^Withdrawn 500\.00 EUR/)).toBeInTheDocument();
});

it('keeps the words of the form while it is sending', async () => {
  let available = account.available;
  service.use(http.get('*/v1/accounts/:id', () => HttpResponse.json({ ...account, available })));
  answersTo('/v1/withdrawals', async () => {
    await delay(1_000);
    return HttpResponse.json(withdrawn, { status: 201 });
  });
  const user = open('/accounts/CUST-0417');
  await user.click(await button('Withdraw'));
  await user.type(screen.getByLabelText('Amount to withdraw, EUR'), '500');
  await user.click(await button(/^Withdraw 500\.00 EUR/));
  // The page asks again when the person comes back to the tab.
  available = 29_000;
  const now = Date.now();
  vi.spyOn(Date, 'now').mockImplementation(() => now + 10_000);
  window.dispatchEvent(new Event('visibilitychange'));
  expect(await screen.findByText('290.00')).toBeInTheDocument();
  const dialog = within(screen.getByRole('dialog'));
  expect(dialog.getByText('Withdraw 500.00 EUR')).toBeInTheDocument();
  expect(dialog.getByText(/CUST-0417 goes down by 500\.00/)).toBeInTheDocument();
  vi.restoreAllMocks();
});

it('starts every dialog with a new decision and a new key', async () => {
  const created = () => HttpResponse.json(deposit, { status: 201 });
  const sent = answersTo('/v1/deposits', created, created);
  const user = open('/accounts/CUST-0417');
  for (const count of [1, 2]) {
    await user.click(await button('Deposit'));
    const amount = screen.getByLabelText('Amount to deposit, EUR');
    expect(amount).toHaveValue('');
    // The second Enter comes while the first is on its way.
    await user.type(amount, '5{Enter}{Enter}');
    expect(await screen.findByText(/^Deposited/)).toBeInTheDocument();
    expect(sent).toHaveLength(count);
  }
  expect(sent[1]?.key).not.toBe(sent[0]?.key);
});

/** Withdraws 500.00 without getting an answer, and closes the dialog. */
async function withdrawUnanswered(user: ReturnType<typeof open>) {
  await user.click(await button('Withdraw'));
  await user.type(screen.getByLabelText('Amount to withdraw, EUR'), '500');
  await user.click(await button(/^Withdraw 500\.00 EUR/));
  await screen.findByRole('heading', { name: 'No answer yet' });
  escape();
}
const notice = () =>
  screen.findByText(/unknown whether the request to withdraw 500\.00 EUR from CUST-0417 went through/);

it('leads back to the unanswered operation instead of starting another one', async () => {
  const sent = answersTo('/v1/withdrawals', noAnswer, () =>
    HttpResponse.json(withdrawn, { status: 201, headers: { 'Idempotency-Replayed': 'true' } }),
  );
  const user = open('/accounts/CUST-0417');
  await withdrawUnanswered(user);
  expect(await notice()).toBeInTheDocument();
  // Another operation on the same account is another decision.
  await user.click(await button('Deposit'));
  expect(screen.getByLabelText('Amount to deposit, EUR')).toBeInTheDocument();
  escape();

  await user.click(await button('Withdraw'));
  const dialog = within(screen.getByRole('dialog'));
  expect(dialog.queryByRole('textbox')).not.toBeInTheDocument();
  await user.click(dialog.getByRole('button', { name: /^Send again/ }));
  expect(await screen.findByText(/Sent twice, moved once/)).toBeInTheDocument();
  expect(sent).toHaveLength(2);
  expect(sent[1]).toEqual(sent[0]);
  expect(screen.queryByText(/It is unknown/)).not.toBeInTheDocument();
});

it('finishes an unanswered operation on another page, after a new sign in of the same person', async () => {
  const sent = answersTo('/v1/withdrawals', noAnswer, () => HttpResponse.json(withdrawn, { status: 201 }));
  const first = open('/accounts/CUST-0417');
  await withdrawUnanswered(first);
  first.leave();

  const other = open('/reconciliation', true, 'berta');
  expect(await screen.findByText('No file was compared yet')).toBeInTheDocument();
  expect(screen.queryByText(/It is unknown/)).not.toBeInTheDocument();
  other.leave();

  const user = open('/reconciliation');
  expect(await notice()).toBeInTheDocument();
  expect(screen.getByRole('link', { name: 'the statement of CUST-0417' })).toBeInTheDocument();
  await user.click(await button('Send again'));
  expect(await screen.findByRole('heading', { name: 'It went through' })).toBeInTheDocument();
  expect(sent[1]).toEqual(sent[0]);
  await user.click(await button('Close'));
  expect(screen.queryByText(/It is unknown/)).not.toBeInTheDocument();
});

it('gives an unanswered operation up only when told that the outcome stays unknown', async () => {
  answersTo('/v1/withdrawals', noAnswer);
  const user = open('/accounts/CUST-0417');
  await withdrawUnanswered(user);
  expect(screen.queryByRole('button', { name: 'Got it' })).not.toBeInTheDocument();
  await user.click(await button('Forget it'));
  expect(within(screen.getByRole('dialog')).getByRole('alert')).toHaveTextContent('It is still unknown');
  await user.click(await button('Keep it'));
  expect(await notice()).toBeInTheDocument();
  await user.click(await button('Forget it'));
  await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Forget it' }));
  expect(screen.queryByText(/It is unknown/)).not.toBeInTheDocument();
  await user.click(await button('Withdraw'));
  expect(screen.getByLabelText('Amount to withdraw, EUR')).toHaveValue('');
});

it('offers no second attempt when the key may be forgotten', async () => {
  answersTo('/v1/withdrawals', noAnswer);
  const user = open('/accounts/CUST-0417');
  await withdrawUnanswered(user);
  user.leave();
  const now = Date.now();
  vi.spyOn(Date, 'now').mockImplementation(() => now + 23 * 3600 * 1000);
  const later = open('/accounts/CUST-0417');
  expect((await notice()).closest('p')).toHaveTextContent('It is too late to send it again.');
  expect(screen.queryByRole('button', { name: 'Send again' })).not.toBeInTheDocument();
  await later.click(await button('Withdraw'));
  expect(screen.getByText('It is too late to send it again.', { selector: 'dialog *' })).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Send again' })).not.toBeInTheDocument();
  vi.restoreAllMocks();
});

it('keeps an operation unanswered when a proxy turns the second attempt away', async () => {
  answersTo('/v1/withdrawals', noAnswer, () => new HttpResponse('Too many requests', { status: 429 }));
  const user = open('/accounts/CUST-0417');
  await withdrawUnanswered(user);
  await user.click(await button('Send again'));
  await waitFor(() => {
    expect(within(screen.getByRole('dialog')).getByRole('button', { name: 'Close' })).toBeEnabled();
  });
  expect(screen.getByRole('heading', { name: 'No answer yet' })).toBeInTheDocument();
});

it('says why the service refused the second attempt', async () => {
  answersTo('/v1/withdrawals', noAnswer, () => problem(422, 'insufficient_funds'));
  const user = open('/accounts/CUST-0417');
  await withdrawUnanswered(user);
  await user.click(await button('Send again'));
  expect(await screen.findByRole('heading', { name: 'Not withdrawn' })).toBeInTheDocument();
  expect(screen.queryByText(/It is unknown/)).not.toBeInTheDocument();
});

it('closes a dialog without a decision when the page goes to a past time and does not bring it back', async () => {
  const goTo = (path: string) => {
    act(() => {
      window.history.replaceState(null, '', path);
      window.dispatchEvent(new PopStateEvent('popstate'));
    });
  };
  const user = open('/accounts/CUST-0417');
  await user.click(await button('Withdraw'));
  goTo('/accounts/CUST-0417?asOf=2026-03-10T00:00:00Z');
  expect(await screen.findByText(/This is a past balance/)).toBeInTheDocument();
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  goTo('/accounts/CUST-0417');
  expect(await button('Withdraw')).toBeInTheDocument();
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
});

it('compares the file that was chosen last, even if an earlier one is read more slowly', async () => {
  const sent: string[] = [];
  service.use(
    http.post('*/v1/reconciliations', async ({ request }) => {
      sent.push(await request.text());
      return problem(400, 'invalid_file');
    }),
    http.get('*/v1/reconciliations', () => page([])),
  );
  /** A file that is read when the test says so. */
  const slow = (name: string) => {
    let finish: (text: string) => void = () => undefined;
    const text = new Promise<string>((resolve) => (finish = resolve));
    return { file: Object.assign(new File([], name), { text: () => text }), finish };
  };
  const [a, b] = [slow('a.csv'), slow('b.csv')];
  const user = open('/reconciliation');
  await user.click(await button('Compare a settlement file'));
  const input = screen.getByLabelText(/^Settlement file, CSV/, { selector: 'input' });
  await user.upload(input, a.file);
  await user.upload(input, b.file);
  const compare = within(screen.getByRole('dialog')).getByRole('button', { name: /^Compare/ });
  expect(compare).toBeDisabled();
  await act(async () => {
    a.finish('text of a');
    await Promise.resolve();
  });
  expect(compare).toBeDisabled();
  b.finish('text of b');
  expect(await screen.findByText('b.csv')).toBeInTheDocument();
  await user.click(compare);
  await waitFor(() => {
    expect(sent).toEqual(['text of b']);
  });
});

it('leads to a new account, but not away while it is being opened', async () => {
  let answer: () => void = () => undefined;
  answersTo('/v1/accounts', async () => {
    await new Promise<void>((resolve) => (answer = resolve));
    return HttpResponse.json(account, { status: 201 });
  });
  const user = open('/payments');
  await user.click(await screen.findByRole('link', { name: 'Accounts' }));
  await user.click(await button('Open an account'));
  await user.type(screen.getByLabelText('Name'), 'Tomas Vrba');
  await user.type(screen.getByLabelText('Account ID'), 'CUST-0417{Enter}');
  act(() => {
    window.history.back();
  });
  await act(() => delay(50));
  expect(screen.getByRole('dialog')).toBeInTheDocument();
  answer();
  expect(await screen.findByText('Opened CUST-0417.')).toBeInTheDocument();
});
