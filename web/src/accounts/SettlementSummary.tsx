import { Link } from 'react-router';
import { type Mismatch, useRun, useRuns } from '../api/queries';
import { formatMinor } from '../money/money';
import { countOf, KIND_WORDS } from '../reconciliation/words';
import { formatDay } from '../ui/time';
import './SettlementSummary.css';

const FIRST = 5;

/** The latest settlement file next to the statement. Left out while there is none. */
export function SettlementSummary({ account, currency }: { account: string; currency: string }) {
  const latest = useRuns(1).data?.pages[0]?.items[0] ?? null;
  const report = useRun(latest?.id ?? null).data;
  if (!report) return null;
  const { reconciliation: run, mismatches } = report;

  return (
    <section aria-labelledby="settlement">
      <h2 id="settlement" className="settlement-title">
        <Link to={`/reconciliation/${run.id}`}>Settlement file, {formatDay(run.date)}</Link>
      </h2>
      {mismatches.length === 0 ? (
        <p className="settlement-lead soft">All {countOf(run.matched, 'line')} agree with the ledger.</p>
      ) : (
        <>
          <p className="settlement-lead soft">
            {countOf(run.mismatchCount, 'mismatch', 'mismatches')}, ledger less file
          </p>
          <ul className="settlement">
            {mismatches.slice(0, FIRST).map((mismatch) => (
              <li key={`${mismatch.transactionId} ${mismatch.lineId ?? ''}`}>
                <strong>{KIND_WORDS[mismatch.kind]}</strong>
                <strong>{differenceOf(mismatch, currency)}</strong>
                <span className="soft">{subjectOf(mismatch, account)}</span>
              </li>
            ))}
          </ul>
          {mismatches.length > FIRST && (
            <p className="settlement-more">
              <Link to={`/reconciliation/${run.id}`}>See all of them</Link>
            </p>
          )}
        </>
      )}
    </section>
  );
}

function subjectOf({ transactionId, accountId, lineId }: Mismatch, account: string): string {
  if (accountId === null) return `Line ${lineId ?? ''}`;
  return `${transactionId}, ${accountId === account ? 'this account' : accountId}`;
}

/** Without a common currency there is no difference. The currency is named when it is not the one of this account. */
function differenceOf(mismatch: Mismatch, currency: string): string {
  const own = mismatch.ledgerCurrency ?? mismatch.fileCurrency;
  if (mismatch.difference === null || own === null) return 'No figure';
  const figure = formatMinor(mismatch.difference, own, true);
  return own === currency ? figure : `${figure} ${own}`;
}
