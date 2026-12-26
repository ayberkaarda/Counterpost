import { type Outcome, outcome } from '../api/client';
import type { Payment } from '../api/queries';
import { useConsole } from '../app/console';
import { formatMinor } from '../money/money';
import { Legend, type Part, Split } from '../ui/Split';
import { AmountField, useAmount } from './fields';
import { OperationDialog } from './OperationDialog';

interface Props {
  payment: Payment;
  onDone: (outcome: Outcome<Payment>) => void;
  onClose: () => void;
}

export function CaptureDialog({ payment, onDone, onClose }: Props) {
  const { api } = useConsole();
  const { currency, payeeAccountId: payee } = payment;
  const held = formatMinor(payment.amount, currency);
  const amount = useAmount(
    currency,
    { minor: payment.amount, over: `The hold is ${held}. Capture that much or less.` },
    held,
  );
  const figure = amount.minor === null ? null : formatMinor(amount.minor, currency);
  const whole = amount.minor === payment.amount;

  const parts: Part[] =
    amount.minor === null
      ? [{ share: payment.amount, tone: 'held', label: 'On hold', figure: held }]
      : [{ share: amount.minor, tone: 'paid', label: `To ${payee}`, figure: figure ?? '' }];
  if (amount.minor !== null && !whole) {
    parts.push({
      share: payment.amount - amount.minor,
      tone: 'available',
      label: 'Back to available',
      figure: `the rest of ${held}`,
    });
  }

  return (
    <OperationDialog
      title={`Capture ${payment.id}`}
      lead={`On hold for ${payee}: ${held} ${currency}`}
      notDone="Not captured"
      action={figure === null ? 'Capture' : `Capture ${figure} ${currency}`}
      acting="Capturing…"
      deed={`capture ${figure ?? held} ${currency}`}
      correctable={false}
      read={() => amount.check()}
      send={(minor, key) =>
        outcome(
          api.POST('/v1/payments/{id}/captures', {
            params: { path: { id: payment.id }, header: { 'Idempotency-Key': key } },
            body: { amount: minor },
          }),
        )
      }
      onDone={onDone}
      onClose={onClose}
    >
      <div className="dialog-split dialog-split-parted">
        <Split parts={parts} />
        <Legend parts={parts} />
      </div>
      <div className="dialog-fields">
        <AmountField
          label="Amount to capture"
          currency={currency}
          amount={amount}
          hint={`Up to ${held}`}
          beside={
            <button
              type="button"
              className="button"
              onClick={() => {
                amount.change(held);
              }}
            >
              Use all {held}
            </button>
          }
        />
      </div>
      <div className="dialog-words">
        <p>
          {figure === null
            ? 'Nothing is sent until the amount is right.'
            : whole
              ? `The whole hold goes to ${payee}. Nothing is released.`
              : `${figure} goes to ${payee}. The rest of the hold becomes available again.`}
        </p>
        <p className="soft">You cannot undo a capture. You can refund it later.</p>
      </div>
    </OperationDialog>
  );
}

export function VoidDialog({ payment, onDone, onClose }: Props) {
  const { api } = useConsole();
  const { currency, payeeAccountId: payee } = payment;
  const held = formatMinor(payment.amount, currency);
  const parts: Part[] = [{ share: 1, tone: 'available', label: 'Back to available', figure: held }];
  return (
    <OperationDialog
      title={`Void ${payment.id}`}
      lead={`On hold for ${payee}: ${held} ${currency}`}
      notDone="Not voided"
      action={`Void ${held} ${currency}`}
      acting="Voiding…"
      danger
      deed={`void the hold of ${held} ${currency}`}
      once="the hold can be released only once"
      where="the holds"
      correctable={false}
      read={() => payment.id}
      send={(id, key) =>
        outcome(
          api.POST('/v1/payments/{id}/void', {
            params: { path: { id }, header: { 'Idempotency-Key': key } },
            body: {},
          }),
        )
      }
      onDone={onDone}
      onClose={onClose}
    >
      <div className="dialog-split">
        <Split parts={parts} />
        <Legend parts={parts} />
      </div>
      <div className="dialog-words">
        <p>
          {payee} is not paid, and {held} becomes available again. The hold cannot be used after this.
        </p>
        <p className="soft">You cannot undo a void.</p>
      </div>
    </OperationDialog>
  );
}

export function RefundDialog({ payment, onDone, onClose }: Props) {
  const { api } = useConsole();
  const { currency, payeeAccountId: payee, payerAccountId: payer } = payment;
  const left = formatMinor(payment.refundable, currency);
  const amount = useAmount(
    currency,
    { minor: payment.refundable, over: `Only ${left} can still be refunded.` },
    left,
  );
  const figure = amount.minor === null ? null : formatMinor(amount.minor, currency);
  const whole = amount.minor === payment.refundable;

  const parts: Part[] = [];
  if (amount.minor === null) {
    parts.push({ share: payment.refundable, tone: 'paid', label: 'Still refundable', figure: left });
  } else {
    if (!whole) {
      parts.push({
        share: payment.refundable - amount.minor,
        tone: 'paid',
        label: `Stays with ${payee}`,
        figure: `the rest of ${left}`,
      });
    }
    parts.push({ share: amount.minor, tone: 'available', label: `Back to ${payer}`, figure: figure ?? '' });
  }
  if (payment.refunded > 0) {
    const before = formatMinor(payment.refunded, currency);
    parts.push({ share: payment.refunded, tone: 'gone', label: 'Refunded before', figure: before });
  }

  return (
    <OperationDialog
      title={`Refund ${payment.id}`}
      lead={`Still refundable: ${left} ${currency}`}
      notDone="Not refunded"
      action={figure === null ? 'Refund' : `Refund ${figure} ${currency}`}
      acting="Refunding…"
      deed={`refund ${figure ?? left} ${currency}`}
      correctable={false}
      read={() => amount.check()}
      send={(minor, key) =>
        outcome(
          api.POST('/v1/payments/{id}/refunds', {
            params: { path: { id: payment.id }, header: { 'Idempotency-Key': key } },
            body: { amount: minor },
          }),
        )
      }
      onDone={onDone}
      onClose={onClose}
    >
      <div className="dialog-split dialog-split-parted">
        <Split parts={parts} />
        <Legend parts={parts} />
      </div>
      <div className="dialog-fields">
        <AmountField
          label="Amount to refund"
          currency={currency}
          amount={amount}
          hint={`Up to ${left}`}
          beside={
            <button
              type="button"
              className="button"
              onClick={() => {
                amount.change(left);
              }}
            >
              Use all {left}
            </button>
          }
        />
      </div>
      <div className="dialog-words">
        <p>
          {figure === null
            ? 'Nothing is sent until the amount is right.'
            : whole
              ? `${figure} goes back to ${payer}. After this, nothing is left to refund.`
              : `${figure} goes back to ${payer}. The rest can still be refunded.`}
        </p>
        <p className="soft">You cannot undo a refund.</p>
      </div>
    </OperationDialog>
  );
}
