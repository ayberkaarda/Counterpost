import { Link, useLocation, useParams } from 'react-router';
import { type Mismatch, type Run, useRun } from '../api/queries';
import { useTitle } from '../app/console';
import { formatMinor } from '../money/money';
import { Note } from '../ui/Note';
import { QueryFailed } from '../ui/QueryFailed';
import { Legend, type Part } from '../ui/Split';
import { Tiles } from '../ui/Tiles';
import { formatDay, formatTime } from '../ui/time';
import { useNarrow } from '../ui/useNarrow';
import { KIND_WORDS } from './words';
import './RunPage.css';

/** What each kind means, for people who do not reconcile every day. */
const MEANINGS: Record<Mismatch['kind'], string> = {
  AMOUNT_DIFFERS: 'Both know it, with different amounts.',
  CURRENCY_DIFFERS: 'Both know it, in different currencies.',
  MISSING_IN_FILE:
    'The ledger has it, but the file has no line for it. Whether the money moved outside is open.',
  MISSING_IN_LEDGER:
    'The file has it, but the ledger has no such deposit, withdrawal or reversal on that day.',
  DUPLICATE_LINE: 'An earlier line of the file has settled it already.',
};

export function RunPage() {
  const { id = '' } = useParams();
  const { state } = useLocation() as { state: unknown };
  const narrow = useNarrow();
  const { data, error, refetch } = useRun(id);
  const title = data ? `Settlement file, ${formatDay(data.reconciliation.date)}` : 'Settlement file';
  useTitle(title);

  if (!data) {
    return error ? (
      <QueryFailed error={error} retry={refetch} what={`run ${id}`} heading="h1" />
    ) : (
      <>
        <h1 className="page-title">{title}</h1>
        <p className="page-lead">{id}</p>
        <div className="note" />
        <div className="skeleton run-skeleton" role="status">
          <span className="visually-hidden">Loading the run</span>
        </div>
      </>
    );
  }
  const { reconciliation: run, mismatches } = data;

  return (
    <>
      <h1 className="page-title">{title}</h1>
      <p className="page-lead">{run.id}</p>
      <Note text={typeof state === 'string' ? state : null} />
      <Result run={run} />
      <p className="run-promise">
        <strong>Nothing was changed in the ledger.</strong> If the ledger is the side that is wrong, correct
        it with a new transaction on the account.
      </p>
      <dl className="run-facts">
        <div>
          <dt>Compared</dt>
          <dd>{formatTime(run.createdAt)} UTC</dd>
        </div>
        <div>
          <dt>Ledger up to</dt>
          <dd>{formatTime(run.coversUntil)} UTC</dd>
        </div>
        <div>
          <dt>Lines in the file</dt>
          <dd>{run.fileLines.toLocaleString('en')}</dd>
        </div>
        <div>
          <dt>SHA-256 of the file</dt>
          <dd className="mono">{run.fileSha256}</dd>
        </div>
      </dl>

      <h2 className="section-title run-mismatches">Mismatches</h2>
      {mismatches.length === 0 ? (
        <p className="run-none soft">The file and the ledger agree on every line.</p>
      ) : narrow ? (
        <MismatchList mismatches={mismatches} />
      ) : (
        <MismatchTable mismatches={mismatches} />
      )}
    </>
  );
}

function Result({ run }: { run: Run }) {
  const parts: Part[] = [
    { share: run.matched, tone: 'paid', label: 'Matched', figure: run.matched.toLocaleString('en') },
    {
      share: run.mismatchCount,
      tone: 'held',
      label: 'Mismatches',
      figure: run.mismatchCount.toLocaleString('en'),
    },
  ];
  const narrow = useNarrow();
  return (
    <>
      <div className="run-result">
        <Tiles parts={parts.filter((part) => part.share > 0)} />
      </div>
      <div className={narrow ? 'run-legend' : 'visually-hidden'}>
        <Legend parts={parts} />
      </div>
    </>
  );
}

function MismatchTable({ mismatches }: { mismatches: Mismatch[] }) {
  return (
    <table className="table mismatches">
      <thead>
        <tr>
          <th scope="col">Kind</th>
          <th scope="col">Transaction</th>
          <th scope="col">Account</th>
          <th scope="col">File line</th>
          <th scope="col" className="number">
            Ledger
          </th>
          <th scope="col" className="number">
            File
          </th>
          <th scope="col" className="number">
            Ledger less file
          </th>
        </tr>
      </thead>
      <tbody>
        {mismatches.map((mismatch) => (
          <tr key={keyOf(mismatch)}>
            <th scope="row">
              <strong>{KIND_WORDS[mismatch.kind]}</strong>
              <span className="mismatch-meaning soft">{MEANINGS[mismatch.kind]}</span>
            </th>
            <td>{mismatch.transactionId}</td>
            <td>{mismatch.accountId === null ? <None /> : <AccountLink id={mismatch.accountId} />}</td>
            <td>{mismatch.lineId ?? <None />}</td>
            <td className="number">
              <Money minor={mismatch.ledgerAmount} currency={mismatch.ledgerCurrency} />
            </td>
            <td className="number">
              <Money minor={mismatch.fileAmount} currency={mismatch.fileCurrency} />
            </td>
            <td className="number strong">
              <Difference mismatch={mismatch} />
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}

function MismatchList({ mismatches }: { mismatches: Mismatch[] }) {
  return (
    <ul className="mismatch-list">
      {mismatches.map((mismatch) => (
        <li key={keyOf(mismatch)}>
          <h3>{KIND_WORDS[mismatch.kind]}</h3>
          <p className="soft">{MEANINGS[mismatch.kind]}</p>
          <dl>
            <dt>Transaction</dt>
            <dd>{mismatch.transactionId}</dd>
            {mismatch.accountId !== null && (
              <>
                <dt>Account</dt>
                <dd>
                  <AccountLink id={mismatch.accountId} />
                </dd>
              </>
            )}
            {mismatch.lineId !== null && (
              <>
                <dt>File line</dt>
                <dd>{mismatch.lineId}</dd>
              </>
            )}
            <dt>Ledger</dt>
            <dd>
              <Money minor={mismatch.ledgerAmount} currency={mismatch.ledgerCurrency} />
            </dd>
            <dt>File</dt>
            <dd>
              <Money minor={mismatch.fileAmount} currency={mismatch.fileCurrency} />
            </dd>
            <dt>Ledger less file</dt>
            <dd>
              <strong>
                <Difference mismatch={mismatch} />
              </strong>
            </dd>
          </dl>
        </li>
      ))}
    </ul>
  );
}

/** A repeated line has the transaction of another mismatch or match, but its own line ID. */
function keyOf({ kind, transactionId, lineId }: Mismatch): string {
  return `${kind} ${transactionId} ${lineId ?? ''}`;
}

function None() {
  return <span className="soft">None</span>;
}

function AccountLink({ id }: { id: string }) {
  return <Link to={`/accounts/${id}`}>{id}</Link>;
}

function Money({ minor, currency }: { minor: number | null; currency: string | null }) {
  if (minor === null || currency === null) return <None />;
  return (
    <>
      {formatMinor(minor, currency)} <span className="soft">{currency}</span>
    </>
  );
}

function Difference({ mismatch }: { mismatch: Mismatch }) {
  const currency = mismatch.ledgerCurrency ?? mismatch.fileCurrency;
  if (mismatch.difference === null || currency === null) {
    return <span className="soft">Not comparable</span>;
  }
  return (
    <>
      {formatMinor(mismatch.difference, currency, true)}{' '}
      <span className="soft mismatch-currency">{currency}</span>
    </>
  );
}
