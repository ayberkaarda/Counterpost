import { useInfiniteQuery, useQuery } from '@tanstack/react-query';
import { useConsole } from '../app/console';
import { answer, type Schemas } from './client';

export type Account = Schemas['AccountView'];
export type Payment = Schemas['PaymentView'];
export type Entry = Schemas['StatementEntry'];
export type Transaction = Schemas['PostedTransaction'];
export type Mismatch = Schemas['Mismatch'];
export type Run = Schemas['ReconciliationView'];

/** The most that the service returns at once. */
const MOST = 200;

export function useAccounts(limit = 50) {
  const { api } = useConsole();
  return useInfiniteQuery({
    queryKey: ['accounts', { limit }],
    queryFn: ({ pageParam }) =>
      answer(
        api.GET('/v1/accounts', {
          params: { query: { limit, ...(pageParam === null ? {} : { cursor: pageParam }) } },
        }),
      ),
    initialPageParam: null as string | null,
    getNextPageParam: (page) => page.nextCursor,
  });
}

export function useAccount(id: string, enabled = true) {
  const { api } = useConsole();
  return useQuery({
    queryKey: ['account', id],
    queryFn: () => answer(api.GET('/v1/accounts/{id}', { params: { path: { id } } })),
    enabled,
  });
}

/** The balance at a time in the past. It is final, so it is asked for only once. */
export function useBalanceAt(id: string, asOf: string | null) {
  const { api } = useConsole();
  return useQuery({
    queryKey: ['balance', id, asOf],
    queryFn: () =>
      answer(
        api.GET('/v1/accounts/{id}/balance', {
          params: { path: { id }, query: asOf === null ? {} : { asOf } },
        }),
      ),
    enabled: asOf !== null,
    staleTime: Infinity,
    refetchInterval: false,
  });
}

/**
 * Payments that wait for a capture or a void with money of this account. The next one to expire comes first, but only if
 * the service returned all of them: the latest ones say nothing about which expires first.
 */
export function useHolds(account: string) {
  const { api } = useConsole();
  return useQuery({
    queryKey: ['holds', account],
    queryFn: () =>
      answer(
        api.GET('/v1/payments', { params: { query: { payer: account, status: 'AUTHORIZED', limit: MOST } } }),
      ),
    select: (page) => {
      const complete = page.nextCursor === null;
      return { complete, holds: complete ? page.items.toSorted(byExpiry) : page.items };
    },
  });
}

export function byExpiry(a: Payment, b: Payment): number {
  return Date.parse(a.expiresAt) - Date.parse(b.expiresAt);
}

/** The statement, the latest entry first. What was posted up to a past time does not change, so it is not refreshed. */
export function useEntries(account: string, asOf: string | null) {
  const { api } = useConsole();
  return useInfiniteQuery({
    queryKey: ['entries', account, asOf],
    queryFn: ({ pageParam }) =>
      answer(
        api.GET('/v1/accounts/{id}/entries', {
          params: {
            path: { id: account },
            query: {
              limit: 26,
              ...(asOf === null ? {} : { asOf }),
              ...(pageParam === null ? {} : { cursor: Number(pageParam) }),
            },
          },
        }),
      ),
    initialPageParam: null as string | null,
    getNextPageParam: (page) => page.nextCursor,
    ...(asOf === null ? {} : { refetchInterval: false, staleTime: Infinity }),
  });
}

export function useTransaction(id: string | null) {
  const { api } = useConsole();
  return useQuery({
    queryKey: ['transaction', id],
    queryFn: () => answer(api.GET('/v1/transactions/{id}', { params: { path: { id: id ?? '' } } })),
    enabled: id !== null,
  });
}

/** What a list can be asked for. `account` is on either side of the payment, `payer` only on the paying one. */
export interface PaymentFilter {
  account?: string;
  payer?: string;
  status?: Payment['status'];
}

export function usePayments(filter: PaymentFilter) {
  const { api } = useConsole();
  return useInfiniteQuery({
    queryKey: ['payments', filter],
    queryFn: ({ pageParam }) =>
      answer(
        api.GET('/v1/payments', {
          params: { query: { ...filter, ...(pageParam === null ? {} : { cursor: Number(pageParam) }) } },
        }),
      ),
    initialPageParam: null as string | null,
    getNextPageParam: (page) => page.nextCursor,
  });
}

export function useTimeline(id: string) {
  const { api } = useConsole();
  return useQuery({
    queryKey: ['timeline', id],
    queryFn: () => answer(api.GET('/v1/payments/{id}/timeline', { params: { path: { id } } })),
  });
}

/** Differences between the ledger and the latest settlement file of each day that concern this account. */
export function useAccountMismatches(account: string) {
  const { api } = useConsole();
  return useQuery({
    queryKey: ['mismatches', account],
    queryFn: () =>
      answer(api.GET('/v1/reconciliations/mismatches', { params: { query: { account, limit: MOST } } })),
  });
}

export function useRuns(limit = 50) {
  const { api } = useConsole();
  return useInfiniteQuery({
    queryKey: ['runs', { limit }],
    queryFn: ({ pageParam }) =>
      answer(
        api.GET('/v1/reconciliations', {
          params: { query: { limit, ...(pageParam === null ? {} : { cursor: Number(pageParam) }) } },
        }),
      ),
    initialPageParam: null as string | null,
    getNextPageParam: (page) => page.nextCursor,
  });
}

/** A run never changes. */
export function useRun(id: string | null) {
  const { api } = useConsole();
  return useQuery({
    queryKey: ['run', id],
    queryFn: () => answer(api.GET('/v1/reconciliations/{id}', { params: { path: { id: id ?? '' } } })),
    enabled: id !== null,
    staleTime: Infinity,
    refetchInterval: false,
  });
}
