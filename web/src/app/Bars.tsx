import { type Query, useQueryClient } from '@tanstack/react-query';
import { useCallback, useState, useSyncExternalStore } from 'react';
import { Link } from 'react-router';
import type { Operation } from '../operations/commands';
import { GiveUpDialog, ResumeDialog } from '../operations/UnansweredDialogs';
import { useTooLate, useUnanswered } from '../operations/useOperation';
import { formatClock } from '../ui/time';
import { sessionHasEnded, useConsole } from './console';
import './Bars.css';

/** What the person must know on any page. Floats above it, so that the numbers stay in place. */
export function Bars() {
  const ended = useShown((queries) => queries.some((query) => sessionHasEnded(query.state.error)));
  const unanswered = useUnanswered();
  const [dialog, setDialog] = useState<{ kind: 'resume' | 'forget'; operation: Operation } | null>(null);
  const close = () => {
    setDialog(null);
  };
  return (
    <>
      <div className="bars">
        {unanswered.map((operation) => (
          <UnansweredBar
            key={operation.key}
            operation={operation}
            onResume={() => {
              setDialog({ kind: 'resume', operation });
            }}
            onForget={() => {
              setDialog({ kind: 'forget', operation });
            }}
          />
        ))}
        {ended ? <SessionBar /> : <RefreshBar />}
      </div>
      {dialog?.kind === 'resume' && <ResumeDialog operation={dialog.operation} onClose={close} />}
      {dialog?.kind === 'forget' && <GiveUpDialog operation={dialog.operation} onClose={close} />}
    </>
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

interface UnansweredBarProps {
  operation: Operation;
  onResume: () => void;
  onForget: () => void;
}

/** Stays until the outcome is known, or until the person decides that it need not be. New numbers alone prove nothing. */
function UnansweredBar({ operation, onResume, onForget }: UnansweredBarProps) {
  const late = useTooLate(operation);
  const { deed, where } = operation.words;
  return (
    <div className="bar bar-unanswered" role="alert">
      <p>
        <strong>It is unknown whether the request to {deed} went through.</strong>{' '}
        {late ? 'It is too late to send it again.' : 'Sending it again is safe.'} Check{' '}
        <Link to={where.path}>{where.name}</Link>
        {late && ' or a settlement file'} before you do it anew.
      </p>
      <div className="bar-actions">
        <button type="button" className="button bar-quiet" onClick={onForget}>
          Forget it
        </button>
        {!late && (
          <button type="button" className="button" onClick={onResume}>
            Send again
          </button>
        )}
      </div>
    </div>
  );
}
