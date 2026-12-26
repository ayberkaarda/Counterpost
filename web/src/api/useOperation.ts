import { useCallback, useRef, useState } from 'react';
import { AnswerLost, Refused } from './client';

export type OperationState<R> =
  | { status: 'ready' }
  | { status: 'sending' }
  /** It is unknown whether money moved. Sending again is safe, because it uses the same key. */
  | { status: 'lost'; key: string }
  | { status: 'refused'; error: Error }
  | { status: 'done'; result: R };

/**
 * Sends one operation that moves money. The idempotency key belongs to what the user decided, not to an HTTP request: it
 * stays the same while the answer is unknown, so that sending again can never move the money twice. The decision itself is
 * frozen for the same reason: `sendAgain` repeats exactly what was sent before. A success is the end: the next operation
 * needs a new component with a new state.
 */
export function useOperation<Input, R>(send: (input: Input, key: string) => Promise<R>) {
  const [state, setState] = useState<OperationState<R>>({ status: 'ready' });
  const pending = useRef<{ input: Input; key: string; lost: boolean } | null>(null);
  const busy = useRef(false);
  // The screen may take a moment to go away after a success. What is pressed in that moment is not a new decision.
  const finished = useRef(false);

  const run = useCallback(async () => {
    const operation = pending.current;
    // A double click must not send twice.
    if (!operation || busy.current || finished.current) return;
    busy.current = true;
    setState({ status: 'sending' });
    try {
      const result = await send(operation.input, operation.key);
      finished.current = true;
      pending.current = null;
      setState({ status: 'done', result });
    } catch (error) {
      // An earlier attempt may have moved the money. Only the ledger can say that it did not, and a request that was
      // turned away at the door (no session, no permission) never reached it.
      const reachedLedger = error instanceof Refused && error.status !== 401 && error.status !== 403;
      if (error instanceof AnswerLost || (operation.lost && !reachedLedger)) {
        operation.lost = true;
        setState({ status: 'lost', key: operation.key });
      } else {
        // The answer is known: nothing moved. The next attempt is a new decision with a new key.
        pending.current = null;
        setState({ status: 'refused', error: error instanceof Error ? error : new Error(String(error)) });
      }
    } finally {
      busy.current = false;
    }
  }, [send]);

  const submit = useCallback(
    (input: Input) => {
      if (busy.current || finished.current) return Promise.resolve();
      if (pending.current)
        return Promise.reject(new Error('The last operation has no answer yet. Send it again.'));
      pending.current = { input, key: crypto.randomUUID(), lost: false };
      return run();
    },
    [run],
  );

  return { state, submit, sendAgain: run };
}
