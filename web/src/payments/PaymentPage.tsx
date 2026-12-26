import { useState } from 'react';
import { Link, useParams } from 'react-router';
import { type Payment, useTimeline } from '../api/queries';
import { useConsole, useTitle } from '../app/console';
import { formatMinor } from '../money/money';
import { CaptureDialog, RefundDialog, VoidDialog } from '../operations/HoldDialogs';
import { Note } from '../ui/Note';
import { QueryFailed } from '../ui/QueryFailed';
import { Step } from './Step';
import './PaymentPage.css';

type Action = 'capture' | 'void' | 'refund';

export function PaymentPage() {
  const { id = '' } = useParams();
  // A new page for every payment: the message and the dialog of one must not appear on the next.
  return <PaymentView key={id} id={id} />;
}

function PaymentView({ id }: { id: string }) {
  useTitle(id);
  const { data, error, refetch } = useTimeline(id);
  const [action, setAction] = useState<Action | null>(null);
  const [note, setNote] = useState<string | null>(null);

  if (!data) {
    return error ? (
      <QueryFailed error={error} retry={refetch} what={`payment ${id}`} heading="h1" />
    ) : (
      <>
        <div className="page-head payment-head">
          <h1 className="page-title page-title-id">{id}</h1>
        </div>
        <div className="note payment-note" />
        <div className="step" role="status">
          <span className="visually-hidden">Loading the payment</span>
          <div className="step-main">
            <span className="skeleton step-title-skeleton" />
            <span className="skeleton step-bar-skeleton" />
          </div>
        </div>
      </>
    );
  }

  const { payment, events } = data;
  const { currency, payerAccountId: payer, payeeAccountId: payee, reference } = payment;
  const close = () => {
    setAction(null);
  };
  const done = (words: string, repeated: boolean) => {
    setNote(`${words}${repeated ? ' Sent twice, moved once.' : ''}`);
    close();
  };

  return (
    <>
      <div className="page-head payment-head">
        <div>
          <h1 className="page-title page-title-id">{payment.id}</h1>
          <p className="page-lead">
            <Link to={`/accounts/${payer}`}>{payer}</Link> pays <Link to={`/accounts/${payee}`}>{payee}</Link>
            , {currency}
            {reference !== null && `, for “${reference}”`}
          </p>
        </div>
        <Actions payment={payment} onChoose={setAction} />
      </div>
      <Note text={note} />

      <ol>
        {events.map((event, index) => (
          <Step
            key={`${event.type} ${event.occurredAt}`}
            payment={payment}
            event={event}
            earlier={events.slice(0, index)}
          />
        ))}
      </ol>

      {action === 'capture' && (
        <CaptureDialog
          payment={payment}
          onDone={({ data: { captured }, repeated }) => {
            done(`Captured ${formatMinor(captured, currency)} ${currency} for ${payee}.`, repeated);
          }}
          onClose={close}
        />
      )}
      {action === 'void' && (
        <VoidDialog
          payment={payment}
          onDone={({ data: { amount }, repeated }) => {
            done(`Voided ${formatMinor(amount, currency)} ${currency}. It is available again.`, repeated);
          }}
          onClose={close}
        />
      )}
      {action === 'refund' && (
        <RefundDialog
          payment={payment}
          onDone={({ data: { refunded }, repeated }) => {
            done(
              `Refunded to ${payer}. All refunds so far: ${formatMinor(refunded, currency)} ${currency}.`,
              repeated,
            );
          }}
          onClose={close}
        />
      )}
    </>
  );
}

/** What the payment comes to now, and what can still be done with it. */
function Actions({ payment, onChoose }: { payment: Payment; onChoose: (action: Action) => void }) {
  const { session } = useConsole();
  const { status, currency } = payment;
  const mayAct = session.can('ledger:write');
  const left = formatMinor(payment.refundable, currency);

  if (status === 'AUTHORIZED') {
    return (
      <div className="payment-actions">
        <p>
          On hold <strong>{formatMinor(payment.amount, currency)}</strong>
        </p>
        {mayAct && (
          <div className="payment-buttons">
            <button
              type="button"
              className="button button-quiet-danger"
              onClick={() => {
                onChoose('void');
              }}
            >
              Void
            </button>
            <button
              type="button"
              className="button"
              onClick={() => {
                onChoose('capture');
              }}
            >
              Capture
            </button>
          </div>
        )}
      </div>
    );
  }
  if (status === 'CAPTURED') {
    return (
      <div className="payment-actions">
        <p>
          Net paid <strong>{left}</strong>
        </p>
        {payment.refundable === 0 ? (
          <span>Nothing is left to refund</span>
        ) : (
          mayAct && (
            <button
              type="button"
              className="button"
              onClick={() => {
                onChoose('refund');
              }}
            >
              Refund up to {left}
            </button>
          )
        )}
      </div>
    );
  }
  return (
    <div className="payment-actions">
      <p>
        <strong className="payment-over">{status === 'VOIDED' ? 'Voided' : 'Expired'}</strong> Nothing was
        paid
      </p>
    </div>
  );
}
