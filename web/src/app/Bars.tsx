import { type Query, useQueryClient } from '@tanstack/react-query';
import { useCallback, useSyncExternalStore } from 'react';
import { formatClock } from '../ui/time';
import { sessionHasEnded, useConsole } from './console';
import type { Unanswered } from './unanswered';
import './Bars.css';

interface Props {
  unanswered: Unanswered[];
  onRead: (operation: Unanswered) => void;
}

/** What the person must know about the numbers on any page. Floats above the page, so that the numbers stay in place. */
export function Bars({ unanswered, onRead }: Props) {
  const ended = useShown((queries) => queries.some((query) => sessionHasEnded(query.state.error)));
  const updatedAt = useShown(oldest);
  return (
    <div className="bars">
      {unanswered.map((operation) => (
        <UnansweredBar
          key={`${operation.deed} ${operation.since}`}
          operation={operation}
          updatedAt={updatedAt}
          onRead={() => {
            onRead(operation);
          }}
        />
      ))}
      {ended ? <SessionBar /> : <RefreshBar />}
    </div>
  );
}

/** Reads something from the queries whose data is on the screen, and again whenever one of them changes. */
function useShown<T extends boolean | number | null>(read: (queries: Query[]) => T): T {
  const cache = useQueryClient().getQueryCache();
  const subscribe = useCallback((changed: () => void) => cache.subscribe(changed), [cache]);
  return useSyncExternalStore(subscribe, () => read(cache.findAll({ type: 'active' })));
}

/** The time of the oldest numbers. Null while there are none. */
function oldest(queries: Query[]): number | null {
  const times = queries
    .filter(({ state }) => state.data !== undefined)
    .map(({ state }) => state.dataUpdatedAt);
  return times.length === 0 ? null : Math.min(...times);
}

/** Has numbers, but could not get newer ones. A query without numbers says so in its own place on the page. */
function isBehind({ state }: Query): boolean {
  return state.data !== undefined && (state.status === 'error' || state.fetchStatus === 'paused');
}

function SessionBar() {
  const { session } = useConsole();
  return (
    <div className="bar" role="alert">
      <p>
        <strong>Your session has ended.</strong> The numbers on this page may be old.
      </p>
      <button type="button" className="button" onClick={() => void session.signIn()}>
        Sign in
      </button>
    </div>
  );
}

function RefreshBar() {
  const queries = useQueryClient();
  const since = useShown((shown) => oldest(shown.filter(isBehind)));
  const trying = useShown((shown) =>
    shown.some((query) => isBehind(query) && query.state.fetchStatus === 'fetching'),
  );
  if (since === null) return null;
  return (
    <div className="bar" role="status">
      <p>
        <strong>Could not refresh.</strong> Numbers are from {formatClock(since)} UTC.
      </p>
      <button
        type="button"
        className="button"
        aria-busy={trying}
        onClick={() => void queries.refetchQueries({ type: 'active', predicate: isBehind })}
      >
        Try again
      </button>
    </div>
  );
}

/** Stays until the person has read it next to numbers that are newer than the operation. */
function UnansweredBar({
  operation: { deed, where, since },
  updatedAt,
  onRead,
}: {
  operation: Unanswered;
  updatedAt: number | null;
  onRead: () => void;
}) {
  const fresh = updatedAt !== null && updatedAt >= since;
  return (
    <div className="bar" role="alert">
      <p>
        <strong>It is unknown whether the request to {deed} went through.</strong>{' '}
        {fresh
          ? `Refreshed at ${formatClock(updatedAt)} UTC: check ${where} before you do it again.`
          : `These numbers are older. Wait for new ones and check ${where} before you do it again.`}
      </p>
      {fresh && (
        <button
          type="button"
          className="button"
          onClick={() => {
            onRead();
            document.getElementById('main')?.focus({ preventScroll: true });
          }}
        >
          Got it
        </button>
      )}
    </div>
  );
}
