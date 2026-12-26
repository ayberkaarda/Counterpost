import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useRef,
  useState,
  useSyncExternalStore,
} from 'react';
import type { Done, Kind, Operation } from './commands';
import { type Answer, type Draft, isTooLate, type Operations, SAFE_FOR } from './operations';

export const OperationsContext = createContext<Operations | null>(null);

export function useOperations(): Operations {
  const operations = useContext(OperationsContext);
  if (!operations) throw new Error('This component needs an OperationsContext.');
  return operations;
}

export function useUnanswered(): Operation[] {
  const operations = useOperations();
  return useSyncExternalStore(operations.subscribe, operations.unanswered);
}

/** True from the moment when the service may have forgotten the key. */
export function useTooLate(operation: Operation): boolean {
  const [late, setLate] = useState(() => isTooLate(operation));
  const { since } = operation;
  useEffect(() => {
    const timer = setTimeout(
      () => {
        setLate(true);
      },
      Math.max(0, since + SAFE_FOR - Date.now()),
    );
    return () => {
      clearTimeout(timer);
    };
  }, [since]);
  return late;
}

export type OperationState<K extends Kind> =
  | { status: 'ready' }
  | { status: 'sending' }
  /** It is unknown whether it was carried out. Sending again is safe, because it uses the same key. */
  | { status: 'lost'; operation: Operation<K>; error: unknown; sending: boolean }
  | { status: 'refused'; error: unknown }
  | { status: 'done'; result: Done<K> };

/**
 * One operation on the screen, from the decision to its outcome. `earlier` is one that still waits for its answer. A
 * success is the end: the next operation needs a new component with a new state.
 */
export function useOperation<K extends Kind>(earlier: Operation<K> | null) {
  const operations = useOperations();
  const [state, setState] = useState<OperationState<K>>(
    earlier ? { status: 'lost', operation: earlier, error: null, sending: false } : { status: 'ready' },
  );
  const pending = useRef(earlier);
  const busy = useRef(false);
  // The screen may take a moment to go away after a success. What is pressed in that moment is not a new decision.
  const finished = useRef(false);

  const follow = useCallback(async (start: () => Promise<Answer<K>>) => {
    // A double click must not send twice.
    if (busy.current || finished.current) return;
    busy.current = true;
    try {
      const answer = await start();
      if (answer.status === 'lost' && pending.current) {
        setState({ status: 'lost', operation: pending.current, error: answer.error, sending: false });
      } else if (answer.status !== 'lost') {
        finished.current = answer.status === 'done';
        pending.current = null;
        setState(answer);
      }
    } finally {
      busy.current = false;
    }
  }, []);

  const submit = useCallback(
    (draft: Draft<K>) =>
      follow(() => {
        setState({ status: 'sending' });
        return operations.send(draft, (operation) => {
          pending.current = operation;
        });
      }),
    [follow, operations],
  );

  const sendAgain = useCallback(async () => {
    const operation = pending.current;
    if (!operation) return;
    await follow(() => {
      setState({ status: 'lost', operation, error: null, sending: true });
      return operations.sendAgain(operation);
    });
  }, [follow, operations]);

  return { state, submit, sendAgain };
}
