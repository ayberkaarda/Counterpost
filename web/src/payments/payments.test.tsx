import { act, screen, waitFor } from '@testing-library/react';
import { delay, http, HttpResponse } from 'msw';
import { expect, it } from 'vitest';
import { button, open } from '../test/console';
import { hold, page, service } from '../test/service';

it('applies a typed account together with a new status and drops the old rows at once', async () => {
  const asked: string[] = [];
  service.use(
    http.get('*/v1/payments', async ({ request }) => {
      asked.push(new URL(request.url).search);
      if (asked.length > 1) await delay('infinite');
      return page([hold]);
    }),
  );
  const user = open('/payments');
  expect(await screen.findByRole('link', { name: hold.id })).toBeInTheDocument();
  await user.type(screen.getByLabelText('Account'), 'cust-0588');
  await user.selectOptions(screen.getByLabelText('Status'), 'Voided');
  await waitFor(() => {
    expect(asked).toHaveLength(2);
  });
  expect(asked[1]).toContain('account=CUST-0588');
  expect(asked[1]).toContain('status=VOIDED');
  expect(screen.queryByRole('link', { name: hold.id })).not.toBeInTheDocument();
});

it('closes the dialog of one payment when the address changes to another', async () => {
  service.use(
    http.get('*/v1/payments/:id/timeline', ({ params }) =>
      HttpResponse.json({ payment: { ...hold, id: params['id'] }, events: [] }),
    ),
  );
  const user = open('/payments/pay_A');
  await user.click(await button('Void'));
  expect(screen.getByRole('dialog')).toBeInTheDocument();
  act(() => {
    window.history.replaceState(null, '', '/payments/pay_B');
    window.dispatchEvent(new PopStateEvent('popstate'));
  });
  expect(await screen.findByRole('heading', { name: 'pay_B' })).toBeInTheDocument();
  expect(await button('Void')).toBeInTheDocument();
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
});

it('keeps a filter by payer when the status changes, and says so', async () => {
  const asked: string[] = [];
  service.use(
    http.get('*/v1/payments', ({ request }) => {
      asked.push(new URL(request.url).search);
      return page([hold]);
    }),
  );
  const user = open('/payments?payer=CUST-0417&status=AUTHORIZED');
  expect(await screen.findByText(/^Only payments that/)).toHaveTextContent('CUST-0417 pays are listed.');
  expect(screen.getByLabelText('Payer')).toHaveValue('CUST-0417');
  await user.selectOptions(screen.getByLabelText('Status'), 'Voided');
  await waitFor(() => {
    expect(asked).toEqual(['?payer=CUST-0417&status=AUTHORIZED', '?payer=CUST-0417&status=VOIDED']);
  });
  await user.click(screen.getByRole('link', { name: 'List what it is paid too' }));
  await waitFor(() => {
    expect(asked.at(-1)).toBe('?account=CUST-0417&status=VOIDED');
  });
  expect(screen.getByLabelText('Account')).toHaveValue('CUST-0417');
  expect(screen.queryByText(/^Only payments that/)).not.toBeInTheDocument();
});
