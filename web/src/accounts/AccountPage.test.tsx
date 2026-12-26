import { screen } from '@testing-library/react';
import { http } from 'msw';
import { expect, it } from 'vitest';
import { button, open } from '../test/console';
import { entry, hold, page, service } from '../test/service';

it('says that a list of holds is not complete and draws only their sum', async () => {
  let search = new URLSearchParams();
  const holds = Array.from({ length: 8 }, (_, index) => ({ ...hold, id: `pay_${index}` }));
  service.use(
    http.get('*/v1/payments', ({ request }) => {
      search = new URL(request.url).searchParams;
      return page(holds, '7');
    }),
  );
  open('/accounts/CUST-0417');
  expect(await screen.findByText(/Only the 8 latest holds are listed here\./)).toBeInTheDocument();
  expect(search.get('payer')).toBe('CUST-0417');
  expect(search.has('account')).toBe(false);
  expect(screen.getByRole('link', { name: 'list of payments' })).toHaveAttribute(
    'href',
    '/payments?payer=CUST-0417&status=AUTHORIZED',
  );
  expect(screen.queryByRole('button', { name: /^Show all/ })).not.toBeInTheDocument();
  expect(await button('Show more holds')).toBeEnabled();
  expect(screen.getByRole('list', { name: 'On hold' })).toHaveTextContent('210.00on hold');
});

it('asks the service for a past statement and offers nothing to do in it', async () => {
  const asked: URLSearchParams[] = [];
  service.use(
    http.get('*/v1/accounts/:id/entries', ({ request }) => {
      const search = new URL(request.url).searchParams;
      asked.push(search);
      const second = { ...entry, entryId: 1, seq: 0, balanceAfter: 5_000, postedAt: '2026-03-08T12:00:00Z' };
      return search.has('cursor')
        ? page([])
        : page([{ ...entry, postedAt: '2026-03-09T12:00:00Z' }, second], '0');
    }),
  );
  const user = open('/accounts/CUST-0417?asOf=2026-03-10T00:00:00Z');
  expect(await screen.findByRole('heading', { name: /txn_DEPOSIT/ })).toBeInTheDocument();
  expect(asked).toHaveLength(1);
  expect(asked[0]?.get('asOf')).toBe('2026-03-10T00:00:00Z');
  const carried = screen.getByRole('row', { name: /Brought forward/ });
  expect(carried).toHaveTextContent('50.00');
  expect(screen.queryByRole('button', { name: 'Reverse' })).not.toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Deposit' })).not.toBeInTheDocument();

  await user.click(await button('Load earlier entries'));
  expect(await screen.findByText('Account opened')).toBeInTheDocument();
  expect(asked[1]?.get('asOf')).toBe('2026-03-10T00:00:00Z');
});
