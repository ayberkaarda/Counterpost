import { Link } from 'react-router';
import { type Mismatch, type Transaction, useTransaction } from '../api/queries';
import { formatMinor } from '../money/money';
import { canReverse } from '../operations/MoneyDialogs';
import { KIND_WORDS } from '../reconciliation/words';
import { QueryFailed } from '../ui/QueryFailed';
import { formatTime } from '../ui/time';
import './TransactionDetail.css';

const TITLES: Record<Transaction['kind'], string> = {
  DEPOSIT: 'Deposit',
  WITHDRAWAL: 'Withdrawal',
  TRANSFER: 'Transfer',
  REVERSAL: 'Reversal',
  CAPTURE: 'Capture',
  REFUND: 'Refund',
};

interface Props {
  transactionId: string;
  account: string;
  mismatch: Mismatch | undefined;
  /** Null when nothing may be done on this page. */
  onReverse: ((transaction: Transaction) => void) | null;
  /** On a phone the row above says already what this is. */
  titled: boolean;
}

/** Both sides of one transaction. */
export function TransactionDetail({ transactionId, account, mismatch, onReverse, titled }: Props) {
  const { data, error, refetch } = useTransaction(transactionId);
  if (!data) {
    return error ? (
      <QueryFailed error={error} retry={refetch} what={`transaction ${transactionId}`} />
    ) : (
      <p className="soft" role="status">
        Loading both entries…
      </p>
    );
  }
  const entries = [...data.entries].sort((a, b) => a.amount - b.amount);

  return (
    <div className="transaction">
      {titled && (
        <>
          <h2 className="transaction-title">
            {TITLES[data.kind]} {data.id}
          </h2>
          <p className="soft transaction-when">{formatTime(data.postedAt)} UTC</p>
        </>
      )}
      <ul>
        {entries.map((entry) => (
          <li key={entry.id} className="transaction-entry">
            <span>
              {entry.accountId === account ? (
                <strong>{entry.accountId}</strong>
              ) : (
                <Link to={`/accounts/${entry.accountId}`}>{entry.accountId}</Link>
              )}
              <small>
                {entry.amount < 0 ? 'Debit' : 'Credit'} #{entry.id}
              </small>
            </span>
            <strong className="transaction-amount">{formatMinor(entry.amount, data.currency, true)}</strong>
          </li>
        ))}
      </ul>
      {/* The ledger refuses to store a transaction whose entries have another sum. */}
      <p className="transaction-sum">
        <span>Sum of both entries</span>
        <strong className="transaction-amount">{formatMinor(0, data.currency)}</strong>
      </p>
      {data.reference !== null && (
        <p className="transaction-line">
          <span className="soft">Reference</span> {data.reference}
        </p>
      )}
      {data.reverses !== null && (
        <p className="transaction-line">
          <span className="soft">Reverses</span> {data.reverses}
        </p>
      )}
      {data.reversedBy !== null && (
        <p className="transaction-line">
          <span className="soft">Reversed by</span> {data.reversedBy}
        </p>
      )}
      {mismatch && <MismatchNote mismatch={mismatch} />}
      {data.paymentId !== null && (
        <p className="transaction-line">
          <Link className="transaction-link" to={`/payments/${data.paymentId}`}>
            Open payment {data.paymentId}
          </Link>
        </p>
      )}
      {onReverse && canReverse(data) && (
        <button
          type="button"
          className="button transaction-reverse"
          onClick={() => {
            onReverse(data);
          }}
        >
          Reverse
        </button>
      )}
    </div>
  );
}

function MismatchNote({ mismatch }: { mismatch: Mismatch }) {
  const { kind, lineId, fileAmount, fileCurrency, ledgerCurrency, difference } = mismatch;
  const file = fileAmount === null || fileCurrency === null ? null : formatMinor(fileAmount, fileCurrency);
  const line = <span className="nowrap">{lineId}</span>;
  return (
    <p className="transaction-mismatch">
      {kind === 'MISSING_IN_FILE' ? (
        <>
          <strong>The settlement file has no line for it.</strong> The ledger has it. Whether the money also
          moved outside is open.
        </>
      ) : kind === 'DUPLICATE_LINE' ? (
        <>
          <strong>The settlement file has it twice.</strong> Line {line} repeats it with {file}.
        </>
      ) : kind === 'AMOUNT_DIFFERS' && difference !== null && ledgerCurrency !== null ? (
        <>
          <strong>The settlement file says {file}.</strong> The ledger is{' '}
          {formatMinor(Math.abs(difference), ledgerCurrency)} {difference > 0 ? 'higher' : 'lower'} than line{' '}
          {line}.
        </>
      ) : (
        <>
          <strong>
            {KIND_WORDS[kind]}: the settlement file says {file} {fileCurrency}.
          </strong>{' '}
          See line {line}.
        </>
      )}
    </p>
  );
}
