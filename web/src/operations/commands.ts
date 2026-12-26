import { type Api, type Outcome, outcome, type Schemas } from '../api/client';
import type { Account, Payment, Run, Transaction } from '../api/queries';
import type { Scope } from '../auth/session';

/** What each operation sends. Plain data, so that an operation without an answer can be stored and sent again. */
export interface Inputs {
  deposit: Schemas['CashRequest'];
  withdraw: Schemas['CashRequest'];
  transfer: Schemas['TransferRequest'];
  authorize: Schemas['AuthorizeRequest'];
  capture: Schemas['CaptureRequest'];
  void: Schemas['VoidRequest'];
  refund: Schemas['RefundRequest'];
  reverse: Schemas['ReversalRequest'];
  open: Schemas['OpenAccountRequest'];
  compare: { date: string; text: string };
}

interface Results {
  deposit: Transaction;
  withdraw: Transaction;
  transfer: Transaction;
  authorize: Payment;
  capture: Payment;
  void: Payment;
  refund: Payment;
  reverse: Transaction;
  open: Account;
  compare: Run;
}

export type Kind = keyof Inputs;
export type Done<K extends Kind> = Outcome<Results[K]>;

/** What the console says about an operation once it was sent, wherever the person is by then. */
export interface Words {
  /** Completes "The request to …", for example "capture 150.00 EUR of pay_1". */
  deed: string;
  /** The heading after a refusal, for example "Not captured". */
  notDone: string;
  /** Why a second attempt is harmless. */
  once: string;
  /** Where the person finds out whether it went through. */
  where: { name: string; path: string };
}

export interface Operation<K extends Kind = Kind> {
  kind: K;
  /** The account, payment or transaction that it changes. Empty for something new. */
  target: string;
  input: Inputs[K];
  words: Words;
  key: string;
  /** When it was sent for the first time. */
  since: number;
  /** Who sent it. Keys belong to a person. */
  subject: string;
}

export function scopeOf(kind: Kind): Scope {
  return kind === 'compare' ? 'reconciliation:write' : 'ledger:write';
}

const header = (key: string) => ({ 'Idempotency-Key': key });

const SEND: { [K in Kind]: (api: Api, operation: Operation<K>) => Promise<Done<K>> } = {
  deposit: (api, { input: body, key }) =>
    outcome(api.POST('/v1/deposits', { params: { header: header(key) }, body })),
  withdraw: (api, { input: body, key }) =>
    outcome(api.POST('/v1/withdrawals', { params: { header: header(key) }, body })),
  transfer: (api, { input: body, key }) =>
    outcome(api.POST('/v1/transfers', { params: { header: header(key) }, body })),
  authorize: (api, { input: body, key }) =>
    outcome(api.POST('/v1/payments', { params: { header: header(key) }, body })),
  capture: (api, { target: id, input: body, key }) =>
    outcome(api.POST('/v1/payments/{id}/captures', { params: { path: { id }, header: header(key) }, body })),
  void: (api, { target: id, input: body, key }) =>
    outcome(api.POST('/v1/payments/{id}/void', { params: { path: { id }, header: header(key) }, body })),
  refund: (api, { target: id, input: body, key }) =>
    outcome(api.POST('/v1/payments/{id}/refunds', { params: { path: { id }, header: header(key) }, body })),
  reverse: (api, { target: id, input: body, key }) =>
    outcome(
      api.POST('/v1/transactions/{id}/reversals', { params: { path: { id }, header: header(key) }, body }),
    ),
  open: (api, { input: body, key }) =>
    outcome(api.POST('/v1/accounts', { params: { header: header(key) }, body })),
  compare: (api, { input: { date, text }, key }) =>
    outcome(
      api.POST('/v1/reconciliations', {
        params: { query: { date }, header: header(key) },
        headers: { 'Content-Type': 'text/csv' },
        body: text,
        bodySerializer: (file: string) => file,
      }),
    ),
};

export function carryOut<K extends Kind>(api: Api, operation: Operation<K>): Promise<Done<K>> {
  return SEND[operation.kind](api, operation);
}
