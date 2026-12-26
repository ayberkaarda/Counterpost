import { act, screen } from '@testing-library/react';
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
  expect(screen.queryByRole('button', { name: /^Show all/ })).not.toBeInTheDocument();
  expect(await button('Show more holds')).toBeEnabled();
  expect(screen.getByRole('list', { name: 'On hold' })).toHaveTextContent('210.00on hold');
});

/** A statement with one entry per page, the latest first, that goes on for as many pages as needed. */
function statement(days: number[]) {
  let asked = 0;
  service.use(
    http.get('*/v1/accounts/:id/entries', ({ request }) => {
      asked += 1;
      const index = Number(new URL(request.url).searchParams.get('cursor') ?? 0);
      const day = String(days[index]).padStart(2, '0');
      const item = {
        ...entry,
        entryId: index,
        postedAt: `2026-03-${day}T12:00:00Z`,
        balanceAfter: day.length * index,
      };
      return page([item], index + 1 < days.length ? String(index + 1) : null);
    }),
  );
  return () => asked;
}

it('loads a past statement until it reaches the time', async () => {
  const asked = statement([20, 19, 18, 9, 8]);
  open('/accounts/CUST-0417?asOf=2026-03-10T00:00:00Z');
  expect(await screen.findByText('9 Mar 12:00:00')).toBeInTheDocument();
  expect(screen.queryByText('18 Mar 12:00:00')).not.toBeInTheDocument();
  expect(await screen.findByRole('heading', { name: /txn_DEPOSIT/ })).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Reverse' })).not.toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Deposit' })).not.toBeInTheDocument();

  // What was loaded for one time may miss entries before another.
  const before = asked();
  act(() => {
    window.history.replaceState(null, '', '/accounts/CUST-0417?asOf=2026-03-19T00:00:00Z');
    window.dispatchEvent(new PopStateEvent('popstate'));
  });
  expect(await screen.findByText('18 Mar 12:00:00')).toBeInTheDocument();
  expect(asked()).toBeGreaterThan(before);
});

it('never brings a balance forward from after the time', async () => {
  const asked = statement([20, 19, 18, 17, 16, 15, 9, 8, 7]);
  const user = open('/accounts/CUST-0417?asOf=2026-03-10T00:00:00Z');
  expect(await screen.findByText(/No entry from before this time is loaded yet/)).toBeInTheDocument();
  expect(asked()).toBe(5);
  expect(screen.queryByText('Brought forward')).not.toBeInTheDocument();
  await user.click(await button('Load earlier entries'));
  await user.click(await button('Load earlier entries'));
  expect(screen.queryByText('Brought forward')).not.toBeInTheDocument();
  await user.click(await button('Load earlier entries'));
  expect(await screen.findByText('Brought forward')).toBeInTheDocument();
  expect(screen.getByText('9 Mar 12:00:00')).toBeInTheDocument();
});
