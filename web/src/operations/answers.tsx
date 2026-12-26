import type { ReactNode, Ref } from 'react';
import { sessionHasEnded, useConsole } from '../app/console';
import { Icon } from '../ui/Icon';
import type { Operation } from './commands';
import { badLines, refusalText } from './refusal';
import { useTooLate } from './useOperation';

interface Props {
  titleId: string;
  /** The button that has the focus first. */
  first: Ref<HTMLButtonElement>;
  onClose: () => void;
}

function Heading({ titleId, icon, children }: { titleId: string; icon: ReactNode; children: ReactNode }) {
  return (
    <h2 id={titleId} className="dialog-title">
      {icon}
      <span>{children}</span>
    </h2>
  );
}

interface LostProps extends Props {
  operation: Operation;
  error: unknown;
  sending: boolean;
  onSend: () => void;
}

/** It was sent, and nobody knows what became of it. */
export function Lost({ titleId, first, operation, error, sending, onSend, onClose }: LostProps) {
  const { session } = useConsole();
  const late = useTooLate(operation);
  const ended = sessionHasEnded(error);
  const { deed, once, where } = operation.words;
  return (
    <>
      <Heading titleId={titleId} icon={<Icon name="warning" size={24} />}>
        No answer yet
      </Heading>
      <div className="dialog-words" role="alert">
        <p>The request to {deed} was sent, but no answer came back. It may or may not have gone through.</p>
        {late ? (
          <p>
            <strong>It is too late to send it again.</strong> The ledger may have forgotten the key, so it
            could happen twice. Check {where.name} or a settlement file instead.
          </p>
        ) : ended ? (
          <p>
            <strong>Your session has ended.</strong> Sign in, then send it again from the notice at the bottom
            of the page.
          </p>
        ) : (
          <p>
            <strong>Sending again is safe.</strong> The same key goes with it, so {once}.
          </p>
        )}
        <p className="dialog-key">
          <span className="soft">Idempotency-Key</span>
          <span className="mono">{operation.key}</span>
        </p>
        <p className="soft">If you close this, a notice stays on every page until the outcome is known.</p>
      </div>
      <div className="dialog-actions">
        <button
          type="button"
          className="button"
          ref={late ? first : null}
          disabled={sending}
          onClick={onClose}
        >
          Close
        </button>
        {!late &&
          (ended ? (
            <button
              type="button"
              className="button button-primary"
              ref={first}
              onClick={() => void session.signIn()}
            >
              Sign in
            </button>
          ) : (
            <button
              type="button"
              className="button button-primary dialog-go"
              ref={first}
              aria-busy={sending}
              onClick={onSend}
            >
              <span data-hidden={sending}>Send again</span>
              <span data-hidden={!sending}>Sending…</span>
            </button>
          ))}
      </div>
    </>
  );
}

interface RefusedProps extends Props {
  notDone: string;
  error: unknown;
  /** Leads back to the form. Null when there is nothing in it that could be corrected. */
  onCorrect: (() => void) | null;
}

/** The answer is known: nothing was done. */
export function NotDone({ titleId, first, notDone, error, onCorrect, onClose }: RefusedProps) {
  const { session } = useConsole();
  const lines = badLines(error);
  const ended = sessionHasEnded(error);
  return (
    <>
      <Heading
        titleId={titleId}
        icon={
          <span className="icon-refused">
            <Icon name="refused" size={24} />
          </span>
        }
      >
        {notDone}
      </Heading>
      <div className="dialog-words" role="alert">
        {ended ? (
          <p>Your session has ended. Nothing was sent.</p>
        ) : lines.length === 0 ? (
          <p>{refusalText(error)}</p>
        ) : (
          <>
            <p>
              The file was refused as a whole, because {lines.length === 1 ? 'one line' : 'some lines'} cannot
              be read. Nothing was compared or stored.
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
        <button type="button" className="button" ref={first} onClick={onClose}>
          Close
        </button>
        {ended ? (
          <button type="button" className="button button-primary" onClick={() => void session.signIn()}>
            Sign in
          </button>
        ) : (
          onCorrect && (
            <button type="button" className="button button-primary" onClick={onCorrect}>
              Change it
            </button>
          )
        )}
      </div>
    </>
  );
}

/** The answer to an operation whose own page is gone. */
export function WentThrough({
  titleId,
  first,
  deed,
  repeated,
  onClose,
}: Props & { deed: string; repeated: boolean }) {
  return (
    <>
      <Heading titleId={titleId} icon={<Icon name="check" size={24} />}>
        It went through
      </Heading>
      <div className="dialog-words" role="status">
        <p>The request to {deed} was carried out once.</p>
        <p className="soft">
          {repeated
            ? 'The first attempt had gone through already.'
            : 'The first attempt had not been carried out.'}
        </p>
      </div>
      <div className="dialog-actions">
        <button type="button" className="button button-primary" ref={first} onClick={onClose}>
          Close
        </button>
      </div>
    </>
  );
}

/** Giving up is a decision of its own, because the key is the only safe way to find out. */
export function GiveUp({
  titleId,
  first,
  operation,
  onForget,
  onClose,
}: Props & { operation: Operation; onForget: () => void }) {
  const { deed, where } = operation.words;
  return (
    <>
      <Heading titleId={titleId} icon={<Icon name="warning" size={24} />}>
        Forget this request?
      </Heading>
      <div className="dialog-words" role="alert">
        <p>
          <strong>It is still unknown</strong> whether the request to {deed} went through. Without its key the
          console cannot find out any more, and doing it anew could do it twice.
        </p>
        <p>Check {where.name} first.</p>
      </div>
      <div className="dialog-actions">
        <button type="button" className="button" onClick={onForget}>
          Forget it
        </button>
        <button type="button" className="button button-primary" ref={first} onClick={onClose}>
          Keep it
        </button>
      </div>
    </>
  );
}
