import { useState } from 'react';
import { type Outcome, outcome } from '../api/client';
import type { Account, Payment, Transaction } from '../api/queries';
import { useConsole } from '../app/console';
import { formatMinor } from '../money/money';
import { AccountField, useOtherAccount } from './AccountField';
import { AmountField, ReferenceField, referenceOf, useAmount } from './fields';
import { OperationDialog } from './OperationDialog';

interface Props<Result> {
  account: Account;
  onDone: (outcome: Outcome<Result>) => void;
  onClose: () => void;
}

const TWO_ENTRIES = 'It is recorded as two entries that add up to zero.';

/** Money that comes in from outside or goes out. */
export function CashDialog({
  kind,
  account,
  onDone,
  onClose,
}: Props<Transaction> & { kind: 'deposit' | 'withdraw' }) {
  const { api } = useConsole();
  const { currency } = account;
  const deposit = kind === 'deposit';
  const available = formatMinor(account.available, currency);
  const amount = useAmount(
    currency,
    deposit ? undefined : { minor: account.available, over: `Only ${available} is available.` },
  );
  const [reference, setReference] = useState('');
  const figure = amount.minor === null ? null : formatMinor(amount.minor, currency);
  const verb = deposit ? 'Deposit' : 'Withdraw';

  return (
    <OperationDialog
      title={`${verb} ${deposit ? 'to' : 'from'} ${account.id}`}
      lead={deposit ? 'Money comes from the settlement account.' : `Available: ${available} ${currency}`}
      notDone={deposit ? 'Not deposited' : 'Not withdrawn'}
      action={figure === null ? verb : `${verb} ${figure} ${currency}`}
      acting={deposit ? 'Depositing…' : 'Withdrawing…'}
      deed={`${kind} ${figure ?? ''} ${currency}`}
      read={() => {
        const minor = amount.check();
        return minor === null
          ? null
          : { accountId: account.id, amount: minor, currency, ...referenceOf(reference) };
      }}
      send={(body, key) => {
        const request = { params: { header: { 'Idempotency-Key': key } }, body };
        return outcome(deposit ? api.POST('/v1/deposits', request) : api.POST('/v1/withdrawals', request));
      }}
      onDone={onDone}
      onClose={onClose}
    >
      <div className="dialog-fields">
        <AmountField
          label={`Amount to ${kind}`}
          currency={currency}
          amount={amount}
          hint={deposit ? 'No upper limit on this account' : `Up to ${available}`}
        />
        <ReferenceField value={reference} onChange={setReference} />
      </div>
      <div className="dialog-words">
        <p>
          {figure === null
            ? 'Nothing is sent until the amount is right.'
            : `${account.id} goes ${deposit ? 'up' : 'down'} by ${figure}. The other side is the settlement account.`}
        </p>
        <p className="soft">{TWO_ENTRIES}</p>
      </div>
    </OperationDialog>
  );
}

export function TransferDialog({ account, onDone, onClose }: Props<Transaction>) {
  const { api } = useConsole();
  const { currency } = account;
  const available = formatMinor(account.available, currency);
  const to = useOtherAccount(account);
  const amount = useAmount(currency, {
    minor: account.available,
    over: `Only ${available} is available.`,
  });
  const [reference, setReference] = useState('');
  const figure = amount.minor === null ? null : formatMinor(amount.minor, currency);

  return (
    <OperationDialog
      title={`Transfer from ${account.id}`}
      lead={`Available: ${available} ${currency}`}
      notDone="Not transferred"
      action={figure === null ? 'Transfer' : `Transfer ${figure} ${currency}`}
      acting="Transferring…"
      deed={`transfer ${figure ?? ''} ${currency} to ${to.account?.id ?? ''}`}
      read={() => {
        const minor = amount.check();
        const other = to.check();
        if (minor === null || other === null) return null;
        return {
          fromAccountId: account.id,
          toAccountId: other.id,
          amount: minor,
          currency,
          ...referenceOf(reference),
        };
      }}
      send={(body, key) =>
        outcome(api.POST('/v1/transfers', { params: { header: { 'Idempotency-Key': key } }, body }))
      }
      onDone={onDone}
      onClose={onClose}
    >
      <div className="dialog-fields">
        <AccountField label="To account" from={account} other={to} />
        <AmountField
          label="Amount to transfer"
          currency={currency}
          amount={amount}
          hint={`Up to ${available}`}
        />
        <ReferenceField value={reference} onChange={setReference} />
      </div>
      <div className="dialog-words">
        <p>
          {figure === null || to.account === null
            ? 'Nothing is sent until the account and the amount are right.'
            : `${figure} goes from ${account.id} to ${to.account.id}, ${to.account.name}.`}
        </p>
        <p className="soft">{TWO_ENTRIES}</p>
      </div>
    </OperationDialog>
  );
}

const DAY = 24 * 3600;
const VALIDITY = [
  [DAY, '1 day'],
  [7 * DAY, '7 days'],
  [30 * DAY, '30 days'],
] as const;

export function AuthorizeDialog({ account, onDone, onClose }: Props<Payment>) {
  const { api } = useConsole();
  const { currency } = account;
  const available = formatMinor(account.available, currency);
  const payee = useOtherAccount(account);
  const amount = useAmount(currency, {
    minor: account.available,
    over: `Only ${available} is available.`,
  });
  const [validity, setValidity] = useState<number>(7 * DAY);
  const [reference, setReference] = useState('');
  const figure = amount.minor === null ? null : formatMinor(amount.minor, currency);
  const period = VALIDITY.find(([seconds]) => seconds === validity)?.[1] ?? '';

  return (
    <OperationDialog
      title={`Authorize a payment from ${account.id}`}
      lead={`Available: ${available} ${currency}`}
      notDone="Not authorized"
      action={figure === null ? 'Authorize' : `Authorize ${figure} ${currency}`}
      acting="Authorizing…"
      deed={`put ${figure ?? ''} ${currency} on hold for ${payee.account?.id ?? ''}`}
      once="the money can be put on hold only once"
      where="the holds"
      read={() => {
        const minor = amount.check();
        const other = payee.check();
        if (minor === null || other === null) return null;
        return {
          payerAccountId: account.id,
          payeeAccountId: other.id,
          amount: minor,
          currency,
          validForSeconds: validity,
          ...referenceOf(reference),
        };
      }}
      send={(body, key) =>
        outcome(api.POST('/v1/payments', { params: { header: { 'Idempotency-Key': key } }, body }))
      }
      onDone={onDone}
      onClose={onClose}
    >
      <div className="dialog-fields">
        <AccountField label="Payee" from={account} other={payee} />
        <AmountField label="Amount to hold" currency={currency} amount={amount} hint={`Up to ${available}`} />
        <label className="field">
          <span className="field-label">Hold for</span>
          <span className="field-row">
            <select
              className="control"
              value={validity}
              onChange={(event) => {
                setValidity(Number(event.target.value));
              }}
            >
              {VALIDITY.map(([seconds, words]) => (
                <option key={seconds} value={seconds}>
                  {words}
                </option>
              ))}
            </select>
          </span>
        </label>
        <ReferenceField value={reference} onChange={setReference} />
      </div>
      <div className="dialog-words">
        <p>
          {figure === null || payee.account === null
            ? 'Nothing is sent until the account and the amount are right.'
            : `${figure} is put on hold for ${payee.account.id}, ${payee.account.name}. If nobody captures it in ${period}, it becomes available again.`}
        </p>
        <p className="soft">A hold lowers available, never posted.</p>
      </div>
    </OperationDialog>
  );
}

interface ReverseProps {
  transaction: Transaction;
  onDone: (outcome: Outcome<Transaction>) => void;
  onClose: () => void;
}

const REVERSED_KIND: Partial<Record<Transaction['kind'], string>> = {
  DEPOSIT: 'deposit',
  WITHDRAWAL: 'withdrawal',
  TRANSFER: 'transfer',
};

/** The service reverses only what is not part of a payment, and only once. */
export function canReverse(transaction: Transaction): boolean {
  return transaction.reversedBy === null && transaction.kind in REVERSED_KIND;
}

export function ReverseDialog({ transaction, onDone, onClose }: ReverseProps) {
  const { api } = useConsole();
  const { currency, entries } = transaction;
  const [reference, setReference] = useState('');
  const kind = REVERSED_KIND[transaction.kind] ?? 'transaction';
  const from = entries.find((entry) => entry.amount > 0);
  const to = entries.find((entry) => entry.amount < 0);
  const figure = from ? formatMinor(from.amount, currency) : '';

  return (
    <OperationDialog
      title={`Reverse ${transaction.id}`}
      lead={`A ${kind} of ${figure} ${currency}`}
      notDone="Not reversed"
      action={`Reverse ${figure} ${currency}`}
      acting="Reversing…"
      deed={`reverse ${figure} ${currency}`}
      correctable={false}
      read={() => referenceOf(reference)}
      send={(body, key) =>
        outcome(
          api.POST('/v1/transactions/{id}/reversals', {
            params: { path: { id: transaction.id }, header: { 'Idempotency-Key': key } },
            body,
          }),
        )
      }
      onDone={onDone}
      onClose={onClose}
    >
      <div className="dialog-fields">
        <ReferenceField value={reference} onChange={setReference} />
      </div>
      <div className="dialog-words">
        <p>
          {figure} goes back from {from?.accountId} to {to?.accountId}. The original stays in the ledger, and
          two new entries cancel it.
        </p>
        <p className="soft">A transaction can be reversed only once. You cannot undo a reversal.</p>
      </div>
    </OperationDialog>
  );
}
