import { screen } from '@testing-library/react';
import { http } from 'msw';
import { expect, it } from 'vitest';
import { button, open } from '../test/console';
import { hold, page, service } from '../test/service';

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
