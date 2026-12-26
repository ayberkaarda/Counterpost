import { screen, waitFor } from '@testing-library/react';
import { delay, http, HttpResponse } from 'msw';
import { expect, it } from 'vitest';
import { answersTo, button, noAnswer, open } from '../test/console';
import { page, problem, service } from '../test/service';

it('keeps saying that an outcome is unknown until the numbers are newer and the person has read it', async () => {
  answersTo('/v1/payments/:id/captures', noAnswer);
  const user = open('/accounts/CUST-0417');
  await user.click(await button(/^Capture pay_HOLD/));
  await user.click(await button(/^Capture 210\.00 EUR/));
  await screen.findByRole('heading', { name: 'No answer yet' });

  service.use(http.get('*/v1/*', () => new HttpResponse(null, { status: 503 })));
  await user.click(await button('Leave'));
  await user.click(await button('Leave'));
  const unknown = await screen.findByText(/unknown whether the request to capture 210\.00 EUR went through/);
  expect(unknown.closest('p')).toHaveTextContent('These numbers are older.');
  expect(screen.queryByRole('button', { name: 'Got it' })).not.toBeInTheDocument();
  expect(await screen.findByText('Could not refresh.', {}, { timeout: 8_000 })).toBeInTheDocument();
  expect(screen.getByText(/Numbers are from \d\d:\d\d:\d\d UTC\./)).toBeInTheDocument();
  expect(screen.getByRole('heading', { name: 'CUST-0417' })).toBeInTheDocument();

  service.resetHandlers();
  await user.click(await button('Try again'));
  await user.click(await button('Got it'));
  expect(screen.queryByText(/It is unknown/)).not.toBeInTheDocument();
  expect(screen.queryByText('Could not refresh.')).not.toBeInTheDocument();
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
