import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import type { Schemas } from '../api/client';
import type { Account, Entry, Payment, Transaction } from '../api/queries';

/** One account with one hold and one deposit, as the service would describe it. */
export const account: Account = {
  id: 'CUST-0417',
  type: 'CUSTOMER',
  currency: 'EUR',
  name: 'Tomas Vrba',
  posted: 100_000,
  held: 21_000,
  available: 79_000,
  openedAt: '2026-01-05T08:00:00Z',
};

export const hold: Payment = {
  id: 'pay_HOLD',
  payerAccountId: account.id,
  payeeAccountId: 'CUST-2310',
  currency: 'EUR',
  amount: 21_000,
  status: 'AUTHORIZED',
  captured: 0,
  refunded: 0,
  refundable: 0,
  reference: null,
  authorizedAt: '2026-01-05T09:00:00Z',
  expiresAt: '2099-01-12T09:00:00Z',
  closedAt: null,
};

export const deposit: Transaction = {
  id: 'txn_DEPOSIT',
  kind: 'DEPOSIT',
  currency: 'EUR',
  reference: null,
  reverses: null,
  reversedBy: null,
  paymentId: null,
  postedAt: '2026-01-05T08:30:00Z',
  entries: [
    { id: 1, accountId: 'SYS-SETTLE-EUR', amount: -100_000, balanceAfter: -100_000 },
    { id: 2, accountId: account.id, amount: 100_000, balanceAfter: 100_000 },
  ],
};

export const entry: Entry = {
  seq: 1,
  entryId: 2,
  transactionId: deposit.id,
  kind: 'DEPOSIT',
  reference: null,
  reverses: null,
  paymentId: null,
  amount: 100_000,
  balanceAfter: 100_000,
  postedAt: deposit.postedAt,
};

type Item = Account | Entry | Payment;
export const page = (items: Item[], nextCursor: string | null = null) =>
  HttpResponse.json({ items, nextCursor });

export const service = setupServer(
  http.get('*/v1/accounts', () => page([account])),
  http.get('*/v1/accounts/:id', () => HttpResponse.json(account)),
  http.get('*/v1/accounts/:id/balance', () =>
    HttpResponse.json({ ...account, accountId: account.id, asOf: account.openedAt }),
  ),
  http.get('*/v1/accounts/:id/entries', () => page([entry])),
  http.get('*/v1/payments', () => page([hold])),
  http.get('*/v1/transactions/:id', () => HttpResponse.json(deposit)),
  http.get('*/v1/reconciliations/mismatches', () => HttpResponse.json([])),
  http.get('*/v1/reconciliations', () => page([])),
);

/** What the service sends when it refuses. */
export function problem(status: number, code: string, detail = 'Rejected') {
  const body: Schemas['Problem'] = { status, code, detail, title: 'Rejected' };
  return HttpResponse.json(body, { status, headers: { 'Content-Type': 'application/problem+json' } });
}
