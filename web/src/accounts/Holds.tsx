import { useState } from 'react';
import { Link } from 'react-router';
import { byExpiry, type Payment } from '../api/queries';
import { useConsole } from '../app/console';
import { formatMinor } from '../money/money';
import { Icon } from '../ui/Icon';
import { dayOf, formatClock, formatTime } from '../ui/time';
import './Holds.css';

/** What became of a hold that was decided on this page. */
export interface Decision {
  payment: Payment;
  word: 'Captured' | 'Voided';
  note: string;
}

interface Props {
  account: string;
  /** The open holds, the next one to expire first if they are complete. */
  holds: Payment[];
  /** False if there are more holds than the service returned. */
  complete: boolean;
  decisions: Decision[];
  onCapture: (payment: Payment) => void;
  onVoid: (payment: Payment) => void;
}

const FIRST = 6;

export function Holds({ account, holds, complete, decisions, onCapture, onVoid }: Props) {
  const [all, setAll] = useState(false);
  const decided = new Map(decisions.map((decision) => [decision.payment.id, decision]));
  // A decided hold keeps its place, so that the next one does not slide under the pointer. Without the order of the
  // complete list it comes first, where it can be seen.
  const cards = [
    ...decisions.map((decision) => decision.payment),
    ...holds.filter((payment) => !decided.has(payment.id)),
  ];
  if (complete) cards.sort(byExpiry);
  if (cards.length === 0) return null;

  return (
    <>
      <ul className="holds" aria-label="Holds">
        {(all ? cards : cards.slice(0, FIRST)).map((payment) => {
          const decision = decided.get(payment.id);
          return decision ? (
            <DecidedHold key={payment.id} decision={decision} />
          ) : (
            <OpenHold key={payment.id} payment={payment} onCapture={onCapture} onVoid={onVoid} />
          );
        })}
      </ul>
      {!all && cards.length > FIRST && (
        <button
          type="button"
          className="button full-on-phone more"
          onClick={() => {
            setAll(true);
          }}
        >
          {complete ? `Show all ${cards.length} holds` : 'Show more holds'}
        </button>
      )}
      {!complete && (
        <p className="holds-more soft">
          Only the {holds.length} latest holds are listed here. There are more in the{' '}
          <Link to={`/payments?account=${account}&status=AUTHORIZED`}>list of payments</Link>.
        </p>
      )}
    </>
  );
}

function OpenHold({
  payment,
  onCapture,
  onVoid,
}: { payment: Payment } & Pick<Props, 'onCapture' | 'onVoid'>) {
  const { session } = useConsole();
  const figure = formatMinor(payment.amount, payment.currency);
  const [now] = useState(() => Date.now());
  const expired = Date.parse(payment.expiresAt) <= now;
  const today = dayOf(payment.expiresAt) === dayOf(now);

  return (
    <li className="hold" tabIndex={-1}>
      <div className="hold-text">
        <p className="hold-name">
          <strong>{figure}</strong>
          <Link to={`/payments/${payment.id}`}>{payment.id}</Link>
        </p>
        {expired ? (
          <p className="hold-note">Expired, about to be released</p>
        ) : today ? (
          <p className="hold-note">
            <strong>Expires today {formatClock(payment.expiresAt).slice(0, 5)}</strong>
          </p>
        ) : (
          <p className="hold-note soft">Expires {formatTime(payment.expiresAt).slice(0, -3)}</p>
        )}
      </div>
      {session.can('ledger:write') && !expired && (
        <div className="hold-actions">
          <button
            type="button"
            className="button button-quiet-danger"
            aria-label={`Void ${payment.id}, ${figure} ${payment.currency}`}
            onClick={() => {
              onVoid(payment);
            }}
          >
            Void
          </button>
          <button
            type="button"
            className="button"
            aria-label={`Capture ${payment.id}, ${figure} ${payment.currency}`}
            onClick={() => {
              onCapture(payment);
            }}
          >
            Capture
          </button>
        </div>
      )}
    </li>
  );
}

function DecidedHold({ decision: { payment, word, note } }: { decision: Decision }) {
  const amount = word === 'Captured' ? payment.captured : payment.amount;
  return (
    <li className="hold hold-decided" tabIndex={-1}>
      <div className="hold-text">
        <p className="hold-name">
          <span className="hold-word">
            <Icon name="check" />
            {word}
          </span>
          <strong>{formatMinor(amount, payment.currency)}</strong>
          <Link to={`/payments/${payment.id}`}>{payment.id}</Link>
        </p>
        <p className="hold-note">{note}</p>
      </div>
    </li>
  );
}
