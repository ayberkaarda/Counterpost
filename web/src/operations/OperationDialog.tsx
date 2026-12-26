import { useQueryClient } from '@tanstack/react-query';
import { type ReactNode, useEffect, useEffectEvent, useId, useRef, useState } from 'react';
import { useBlocker } from 'react-router';
import type { Outcome } from '../api/client';
import { type OperationState, useOperation } from '../api/useOperation';
import { sessionHasEnded, useConsole } from '../app/console';
import { useLeaveUnanswered } from '../app/unanswered';
import { Icon } from '../ui/Icon';
import { Dialog } from './Dialog';
import { badLines, refusalText } from './refusal';

/** What the dialog says about the operation. */
interface Words {
  title: string;
  lead: ReactNode;
  /** The heading after a refusal, for example "Not captured". */
  notDone: string;
  /** The button in words, for example "Capture 150.00 EUR", and while it is sending. */
  action: string;
  acting: string;
  danger?: boolean;
  /** Completes "The request to …", for example "capture 150.00 EUR". */
  deed: string;
  /** Why a second attempt is harmless. */
  once?: string;
  /** Where the person finds out whether it went through. */
  where?: string;
  children: ReactNode;
}

interface Props<Input, Result> extends Words {
  /** False when a refusal is final, because there is nothing in the form that could be corrected. */
  correctable?: boolean;
  /** Reads the form. Null means that a field is not right yet; it says so itself. */
  read: () => Input | null;
  send: (input: Input, key: string) => Promise<Outcome<Result>>;
  onDone: (outcome: Outcome<Result>) => void;
  onClose: () => void;
}

/**
 * The only way in which the console changes something. It says what will happen, sends it once, and stays open while it
 * is unknown whether it happened.
 */
export function OperationDialog<Input, Result>(props: Props<Input, Result>) {
  const { correctable = true, onDone, onClose } = props;
  const { session } = useConsole();
  const queries = useQueryClient();
  const leaveUnanswered = useLeaveUnanswered();
  const titleId = useId();
  const cancel = useRef<HTMLButtonElement>(null);
  const go = useRef<HTMLButtonElement>(null);
  const [ended, setEnded] = useState(false);
  const [leaving, setLeaving] = useState(false);
  const [corrected, setCorrected] = useState<OperationState<Outcome<Result>> | null>(null);

  const { state, submit, sendAgain } = useOperation(async (input: Input, key: string) => {
    setEnded(false);
    try {
      return await props.send(input, key);
    } catch (error) {
      setEnded(sessionHasEnded(error));
      throw error;
    }
  });
  const phase = state === corrected ? 'ready' : state.status;

  // The page behind keeps refreshing, and with it the limits and balances from which the words are made. From the moment
  // of sending the dialog speaks only about what was sent.
  const [sent, setSent] = useState<Words>(props);
  const {
    title,
    lead,
    notDone,
    action,
    acting,
    danger = false,
    deed,
    children,
  } = phase === 'ready' ? props : sent;
  const { once = 'the money can move only once', where = 'the statement' } = sent;
  const unanswered = phase === 'sending' || phase === 'lost';

  // The key exists only here. Leaving the page would lose it.
  const blocker = useBlocker(unanswered);
  const mayLeave = useRef(false);
  useEffect(() => {
    if (!unanswered) return;
    const warn = (event: BeforeUnloadEvent) => {
      if (!mayLeave.current) event.preventDefault();
    };
    window.addEventListener('beforeunload', warn);
    return () => {
      window.removeEventListener('beforeunload', warn);
    };
  }, [unanswered]);
  const asksToLeave = phase === 'lost' && (leaving || blocker.state === 'blocked');

  const settled = useEffectEvent(() => {
    if (state.status === 'done') onDone(state.result);
  });
  useEffect(() => {
    if (state.status === 'ready' || state.status === 'sending') return;
    // Whatever the answer was, the page behind may show old numbers.
    void queries.invalidateQueries();
    settled();
  }, [state, queries]);

  useEffect(() => {
    const target = unanswered ? go : cancel;
    target.current?.focus({ preventScroll: true });
  }, [phase, unanswered, asksToLeave]);

  const leave = () => {
    leaveUnanswered({ deed, where });
    void queries.invalidateQueries();
    if (blocker.state === 'blocked') blocker.proceed();
    else onClose();
  };

  const signIn = () => {
    mayLeave.current = true;
    void session.signIn();
  };

  if (asksToLeave) {
    return (
      <Dialog titleId={titleId} locked onDismiss={onClose}>
        <h2 id={titleId} className="dialog-title">
          <Icon name="warning" size={24} />
          <span>Leave without an answer?</span>
        </h2>
        <div className="dialog-words" role="alert">
          <p>
            It is still unknown whether the request to {deed} went through, and the key is forgotten when you
            leave.
          </p>
          <p>Check {where} before you do the same thing again. It may already be there.</p>
        </div>
        <div className="dialog-actions">
          <button type="button" className="button" onClick={leave}>
            Leave
          </button>
          <button
            type="button"
            className="button button-primary"
            ref={go}
            onClick={() => {
              setLeaving(false);
              if (blocker.state === 'blocked') blocker.reset();
            }}
          >
            Go back
          </button>
        </div>
      </Dialog>
    );
  }

  if (phase === 'lost' && state.status === 'lost') {
    return (
      <Dialog titleId={titleId} locked onDismiss={onClose}>
        <h2 id={titleId} className="dialog-title">
          <Icon name="warning" size={24} />
          <span>No answer yet</span>
        </h2>
        <div className="dialog-words" role="alert">
          <p>The request to {deed} was sent, but no answer came back. It may or may not have gone through.</p>
          {ended ? (
            <p>
              <strong>Your session has ended.</strong> If sending again does not work, sign in and check{' '}
              {where} before you do the same thing again.
            </p>
          ) : (
            <p>
              <strong>Sending again is safe.</strong> The same key goes with it, so {once}.
            </p>
          )}
          <p className="dialog-key">
            <span className="soft">Idempotency-Key</span>
            <span className="mono">{state.key}</span>
          </p>
        </div>
        <div className="dialog-actions">
          {ended ? (
            <button type="button" className="button" onClick={signIn}>
              Sign in
            </button>
          ) : (
            <button
              type="button"
              className="button"
              onClick={() => {
                setLeaving(true);
              }}
            >
              Leave
            </button>
          )}
          <button type="button" className="button button-primary" ref={go} onClick={() => void sendAgain()}>
            Send again
          </button>
        </div>
      </Dialog>
    );
  }

  if (phase === 'refused' && state.status === 'refused') {
    const lines = badLines(state.error);
    return (
      <Dialog titleId={titleId} locked={false} onDismiss={onClose}>
        <h2 id={titleId} className="dialog-title">
          <span className="icon-refused">
            <Icon name="refused" size={24} />
          </span>
          <span>{notDone}</span>
        </h2>
        <div className="dialog-words" role="alert">
          {ended ? (
            <p>Your session has ended. Nothing was sent.</p>
          ) : lines.length === 0 ? (
            <p>{refusalText(state.error)}</p>
          ) : (
            <>
              <p>
                The file was refused as a whole, because {lines.length === 1 ? 'one line' : 'some lines'}{' '}
                cannot be read. Nothing was compared or stored.
              </p>
              <ul className="dialog-errors">
                {lines.map((line) => (
                  <li key={line}>{line}</li>
                ))}
              </ul>
            </>
          )}
        </div>
        <div className="dialog-actions">
          <button type="button" className="button" ref={cancel} onClick={onClose}>
            Close
          </button>
          {ended ? (
            <button type="button" className="button button-primary" onClick={signIn}>
              Sign in
            </button>
          ) : (
            correctable && (
              <button
                type="button"
                className="button button-primary"
                onClick={() => {
                  setCorrected(state);
                }}
              >
                Change it
              </button>
            )
          )}
        </div>
      </Dialog>
    );
  }

  // Also shown for the moment between the answer and the closing of the dialog.
  const busy = phase === 'sending' || phase === 'done';
  return (
    <Dialog titleId={titleId} locked={busy} onDismiss={onClose}>
      <form
        noValidate
        onSubmit={(event) => {
          event.preventDefault();
          if (busy) return;
          const input = props.read();
          if (input === null) return;
          setSent(props);
          void submit(input);
        }}
      >
        <h2 id={titleId} className="dialog-title">
          <span>{title}</span>
        </h2>
        <p className="dialog-lead">{lead}</p>
        <fieldset disabled={busy}>{children}</fieldset>
        <div className="dialog-actions">
          <button type="button" className="button" ref={cancel} disabled={busy} onClick={onClose}>
            Cancel
          </button>
          <button
            type="submit"
            ref={go}
            className={`button dialog-go ${danger ? 'button-danger' : 'button-primary'}`}
            aria-busy={busy}
          >
            <span data-hidden={busy}>{action}</span>
            <span data-hidden={!busy}>{acting}</span>
          </button>
        </div>
      </form>
    </Dialog>
  );
}
