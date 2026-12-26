import { type ReactNode, useEffect, useEffectEvent, useId, useRef, useState } from 'react';
import { useBlocker } from 'react-router';
import { Lost, NotDone } from './answers';
import type { Done, Inputs, Kind, Words } from './commands';
import { Dialog } from './Dialog';
import { type OperationState, useOperation, useOperations } from './useOperation';

/** What the form says about the operation. */
interface Form {
  title: string;
  lead: string;
  /** The button in words, for example "Capture 150.00 EUR", and while it is sending. */
  action: string;
  acting: string;
  danger?: boolean;
  children: ReactNode;
}

interface Props<K extends Kind> extends Form, Omit<Words, 'once'> {
  kind: K;
  /** The account, payment or transaction that it changes. Empty for something new. */
  target: string;
  once?: string;
  /** False when a refusal is final, because there is nothing in the form that could be corrected. */
  correctable?: boolean;
  /** False while something is not there yet that will be sent. */
  complete?: boolean;
  /** Reads the form. Null means that a field is not right yet; it says so itself. */
  read: () => Inputs[K] | null;
  onDone: (outcome: Done<K>) => void;
  onClose: () => void;
}

/**
 * The only way in which the console changes something. It says what will happen, sends it once, and says what came of it.
 * While an earlier operation of the same kind on the same thing has no answer, it leads to that one instead.
 */
export function OperationDialog<K extends Kind>(props: Props<K>) {
  const { kind, target, notDone, correctable = true, complete = true, onDone, onClose } = props;
  const operations = useOperations();
  const titleId = useId();
  const first = useRef<HTMLButtonElement>(null);
  const [earlier] = useState(() => operations.find(kind, target));
  const { state, submit, sendAgain } = useOperation(earlier);
  const [corrected, setCorrected] = useState<OperationState<K> | null>(null);
  const phase = state === corrected ? 'ready' : state.status;

  // The page behind keeps refreshing, and with it the limits and balances from which the words are made. From the moment
  // of sending the dialog speaks only about what was sent.
  const [sent, setSent] = useState<Form>(props);
  const { title, lead, action, acting, danger = false, children } = phase === 'ready' ? props : sent;

  // Also shown for the moment between the answer and the closing of the dialog.
  const busy = phase === 'sending' || phase === 'done';
  const sending = phase === 'sending' || (state.status === 'lost' && state.sending);
  // The answer belongs to this page, so the back button waits for it. What the page does with the answer may lead away.
  const blocker = useBlocker(sending);
  useEffect(() => {
    if (!sending && blocker.state === 'blocked') blocker.reset();
  }, [sending, blocker]);

  const settled = useEffectEvent(() => {
    if (state.status === 'done') onDone(state.result);
  });
  useEffect(() => {
    settled();
  }, [state]);

  useEffect(() => {
    first.current?.focus({ preventScroll: true });
  }, [phase]);

  return (
    <Dialog titleId={titleId} locked={busy || sending} onDismiss={onClose}>
      {phase === 'lost' && state.status === 'lost' ? (
        <Lost
          titleId={titleId}
          first={first}
          operation={state.operation}
          error={state.error}
          sending={state.sending}
          onSend={() => void sendAgain()}
          onClose={onClose}
        />
      ) : phase === 'refused' && state.status === 'refused' ? (
        <NotDone
          titleId={titleId}
          first={first}
          notDone={notDone}
          error={state.error}
          onCorrect={
            correctable
              ? () => {
                  setCorrected(state);
                }
              : null
          }
          onClose={onClose}
        />
      ) : (
        <form
          noValidate
          onSubmit={(event) => {
            event.preventDefault();
            if (busy || !complete) return;
            const input = props.read();
            if (input === null) return;
            setSent(props);
            const { deed, once = 'the money can move only once', where } = props;
            void submit({ kind, target, input, words: { deed, notDone, once, where } });
          }}
        >
          <h2 id={titleId} className="dialog-title">
            <span>{title}</span>
          </h2>
          <p className="dialog-lead">{lead}</p>
          <fieldset disabled={busy}>{children}</fieldset>
          <div className="dialog-actions">
            <button
              type="button"
              className="button"
              ref={busy ? null : first}
              disabled={busy}
              onClick={onClose}
            >
              Cancel
            </button>
            <button
              type="submit"
              ref={busy ? first : null}
              className={`button dialog-go ${danger ? 'button-danger' : 'button-primary'}`}
              aria-busy={busy}
              disabled={!complete}
            >
              <span data-hidden={busy}>{action}</span>
              <span data-hidden={!busy}>{acting}</span>
            </button>
          </div>
        </form>
      )}
    </Dialog>
  );
}
