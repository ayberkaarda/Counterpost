import { screen, within } from '@testing-library/react';
import { delay, http, HttpResponse } from 'msw';
import { expect, it } from 'vitest';
import { answersTo, button, noAnswer, open } from '../test/console';
import { account, deposit, service } from '../test/service';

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
  expect(await screen.findByText(/The request to withdraw 500\.00 EUR was sent/)).toBeInTheDocument();
  expect(await screen.findByText('290.00')).toBeInTheDocument();

  const dialog = within(screen.getByRole('dialog'));
  expect(dialog.getByRole('alert')).toHaveTextContent('withdraw 500.00 EUR');
  await user.click(await button('Send again'));
  expect(dialog.getByText('Withdraw 500.00 EUR')).toBeInTheDocument();
  expect(dialog.getByText(/CUST-0417 goes down by 500\.00/)).toBeInTheDocument();
  expect(dialog.queryByText(/Nothing is sent/)).not.toBeInTheDocument();
  expect(await screen.findByText(/^Withdrawn 500\.00 EUR/)).toBeInTheDocument();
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
