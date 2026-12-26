import { screen, waitFor } from '@testing-library/react';
import { delay, http, HttpResponse } from 'msw';
import { expect, it } from 'vitest';
import { answersTo, button, open } from '../test/console';
import { page, problem, service } from '../test/service';

it('says from when the numbers are while it cannot get new ones', async () => {
  const user = open('/accounts/CUST-0417');
  await screen.findByText('Sum of both entries');
  service.use(http.get('*/v1/*', () => new HttpResponse(null, { status: 503 })));
  answersTo('/v1/deposits', () => problem(422, 'balance_limit_exceeded'));
  await user.click(await button('Deposit'));
  await user.type(screen.getByLabelText('Amount to deposit, EUR'), '5{Enter}');
  await user.click(await button('Close'));
  expect(await screen.findByText('Could not refresh.', {}, { timeout: 8_000 })).toBeInTheDocument();
  expect(screen.getByText(/Numbers are from \d\d:\d\d:\d\d UTC\./)).toBeInTheDocument();
  expect(screen.getByRole('heading', { name: 'CUST-0417' })).toBeInTheDocument();

  service.resetHandlers();
  await user.click(await button('Try again'));
  await waitFor(() => {
    expect(screen.queryByText('Could not refresh.')).not.toBeInTheDocument();
  });
}, 15_000);

it('asks again for what an ended session refused as soon as the session works', async () => {
  let asked = 0;
  service.use(
    http.get('*/v1/reconciliations/mismatches', () => {
      asked += 1;
      return asked === 1 ? problem(401, 'unauthenticated') : HttpResponse.json([]);
    }),
    http.get('*/v1/accounts/:id/entries', async () => {
      await delay(100);
      return page([]);
    }),
  );
  open('/accounts/CUST-0417');
  await waitFor(() => {
    expect(asked).toBe(2);
  });
  await waitFor(() => {
    expect(screen.queryByText('Your session has ended.')).not.toBeInTheDocument();
  });
});
