import type { Schemas } from '../api/client';
import { type Payment, useTransaction } from '../api/queries';
import { formatMinor } from '../money/money';
import { QueryFailed } from '../ui/QueryFailed';
import { Legend, type Part } from '../ui/Split';
import { Tiles } from '../ui/Tiles';
import { formatClock, formatTime } from '../ui/time';
import { useNarrow } from '../ui/useNarrow';

type Event = Schemas['TimelineEvent'];

const TITLES: Record<Event['type'], string> = {
  AUTHORIZED: 'Authorize',
  CAPTURED: 'Capture',
  VOIDED: 'Void',
  EXPIRED: 'Expiry',
  REFUNDED: 'Refund',
};

const NOTES: Partial<Record<Event['type'], string>> = {
  AUTHORIZED: 'No ledger entries. A hold lowers available, never posted.',
  VOIDED: 'No ledger entries. The hold is over, and the payee was not paid.',
  EXPIRED: 'No ledger entries. Nobody captured the payment in time, so the hold is over.',
};

interface Props {
  payment: Payment;
  event: Event;
  earlier: Event[];
  latestRefund: boolean;
}

/** One step in the life of a payment: what it did to the money, and the request behind it. */
export function Step({ payment, event, earlier, latestRefund }: Props) {
  const narrow = useNarrow();
  const parts = partsOf(payment, event, earlier, latestRefund);
  // A part narrower than an eighth of the bar has no room for its words, so the legend says them.
  const legend = narrow || parts.some(({ share }) => share < payment.amount / 8);
  const facts = <Facts payment={payment} event={event} />;

  return (
    <li className="step">
      <div className="step-main">
        <div className="step-title">
          <h2>{TITLES[event.type]}</h2>
          <span className="soft">{formatTime(event.occurredAt)} UTC</span>
        </div>
        <Tiles parts={parts} />
        <div className={legend ? undefined : 'visually-hidden'}>
          <Legend parts={parts.filter((part) => part.tone !== 'empty')} />
        </div>
        {event.transactionId === null ? (
          <p className="step-note">{NOTES[event.type]}</p>
        ) : (
          <Entries transactionId={event.transactionId} />
        )}
      </div>
      {narrow ? (
        <details className="step-more">
          <summary>Request, balances and events</summary>
          {facts}
        </details>
      ) : (
        <div className="step-facts">{facts}</div>
      )}
    </li>
  );
}

/**
 * The areas of a step, in proportion to the authorized amount. A figure is given only where the service names it:
 * neither the released part of a capture nor the state after an earlier refund is a field of the API.
 */
function partsOf(payment: Payment, event: Event, earlier: Event[], latestRefund: boolean): Part[] {
  const {
    currency,
    amount: whole,
    captured,
    refundable,
    payerAccountId: payer,
    payeeAccountId: payee,
  } = payment;
  const { amount } = event;
  const figure = formatMinor(amount, currency);
  switch (event.type) {
    case 'AUTHORIZED':
      return [
        { share: whole, tone: 'held', label: `On hold until ${formatTime(payment.expiresAt)}`, figure },
      ];
    case 'VOIDED':
    case 'EXPIRED':
      return [{ share: whole, tone: 'available', label: 'Available again', figure }];
    case 'CAPTURED': {
      const parts: Part[] = [{ share: amount, tone: 'paid', label: `To ${payee}`, figure }];
      if (amount < whole) {
        parts.push({
          share: whole - amount,
          tone: 'available',
          label: 'Released, back to available',
          short: 'Released',
          figure: 'the rest',
        });
      }
      return parts;
    }
    case 'REFUNDED': {
      const before = earlier
        .filter((other) => other.type === 'REFUNDED')
        .reduce((share, other) => share + other.amount, 0);
      const parts: Part[] = [
        {
          share: captured - before - amount,
          tone: 'paid',
          label: `Stays with ${payee}`,
          ...(latestRefund ? { figure: formatMinor(refundable, currency) } : {}),
        },
        { share: amount, tone: 'available', label: `Refunded to ${payer}`, short: 'Refunded', figure },
        { share: before, tone: 'gone', label: 'Refunded before', short: 'Before' },
        { share: whole - captured, tone: 'empty', label: 'Never captured' },
      ];
      return parts.filter((part) => part.share > 0);
    }
  }
}

function Entries({ transactionId }: { transactionId: string }) {
  const narrow = useNarrow();
  const { data, error, refetch } = useTransaction(transactionId);
  if (!data && error)
    return <QueryFailed error={error} retry={refetch} what={`transaction ${transactionId}`} />;
  const entries = data ? [...data.entries].sort((a, b) => a.amount - b.amount) : [null, null];

  return (
    <table className="step-entries" aria-label="Ledger entries" aria-busy={!data}>
      <tbody>
        {entries.map((entry, index) => (
          <tr key={index}>
            <th scope="row">{entry?.accountId ?? <>&nbsp;</>}</th>
            <td className="soft">{entry && `${entry.amount < 0 ? 'Debit' : 'Credit'} #${entry.id}`}</td>
            {!narrow && (
              <td className="soft">{entry && `${String(entry.amount).replace('-', '\u2212')} minor`}</td>
            )}
            <td>{entry && data && formatMinor(entry.amount, data.currency, true)}</td>
          </tr>
        ))}
      </tbody>
      <tfoot>
        <tr>
          <th scope="row">Sum</th>
          <td />
          {!narrow && <td />}
          {/* The ledger refuses to store a transaction whose entries have another sum. */}
          <td>{data ? formatMinor(0, data.currency) : <>&nbsp;</>}</td>
        </tr>
      </tfoot>
    </table>
  );
}

function Facts({ payment, event: { type, payer, request, events } }: { payment: Payment; event: Event }) {
  const money = (minor: number) => formatMinor(minor, payment.currency);
  const partition = events.find((event) => event.partition !== null)?.partition ?? null;
  return (
    <div className="facts">
      <div className="facts-request">
        {request ? (
          <>
            <p className="mono">{request.operation}</p>
            <p className="soft">
              Key <span className="mono">{request.idempotencyKey}</span>
            </p>
            <Received request={request} movesMoney={type === 'CAPTURED' || type === 'REFUNDED'} />
          </>
        ) : type === 'EXPIRED' ? (
          <p>No request. The service ended the hold when its time was over.</p>
        ) : (
          <p>The record of this request is older than its retention period and was deleted.</p>
        )}
      </div>
      <div>
        <p className="soft">Payer {payment.payerAccountId}</p>
        <Change name="Posted" before={money(payer.postedBefore)} after={money(payer.postedAfter)} />
        <Change name="Available" before={money(payer.availableBefore)} after={money(payer.availableAfter)} />
      </div>
      <div>
        <p className="soft">Events published{partition !== null && `, partition ${partition}`}</p>
        {events.length === 0 && <p>No longer kept in the outbox</p>}
        <ul>
          {events.map((event) => (
            <li key={event.id}>
              {event.type}, {event.offset === null ? 'not published yet' : `offset ${event.offset}`}
            </li>
          ))}
        </ul>
      </div>
    </div>
  );
}

function Change({ name, before, after }: { name: string; before: string; after: string }) {
  return before === after ? (
    <p>
      {name} <strong>{after}</strong>, unchanged
    </p>
  ) : (
    <p>
      {name} {before} to <strong>{after}</strong>
    </p>
  );
}

function Received({ request, movesMoney }: { request: Schemas['Request']; movesMoney: boolean }) {
  const { receivedCount: count, status, lastReceivedAt } = request;
  if (count === 1) return <p>Received once, answered {status}.</p>;
  return (
    <p>
      <strong>
        Received {count === 2 ? 'twice' : `${count} times`}, {movesMoney ? 'moved money' : 'carried out'}{' '}
        once.
      </strong>{' '}
      The {count === 2 ? 'repeat' : 'last repeat'} at {formatClock(lastReceivedAt)} got the original {status}.
    </p>
  );
}
