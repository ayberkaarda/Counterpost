import { type ReactNode, useState } from 'react';
import { Link } from 'react-router';
import { type Account, type Entry, type Mismatch, useEntries } from '../api/queries';
import { formatMinor } from '../money/money';
import { badgeOf, countOf } from '../reconciliation/words';
import { Icon } from '../ui/Icon';
import { LoadMore } from '../ui/LoadMore';
import { QueryFailed } from '../ui/QueryFailed';
import { SkeletonRows } from '../ui/SkeletonRows';
import { formatTime } from '../ui/time';
import { useNarrow } from '../ui/useNarrow';
import './Statement.css';

interface Props {
  account: Account;
  entries: ReturnType<typeof useEntries>;
  /** Only entries up to this time are shown. Null for all of them. */
  asOf: string | null;
  mismatches: Mismatch[];
  /** The transaction whose two sides are shown. */
  selected: string | null;
  onSelect: (transactionId: string | null) => void;
  /** Both sides of the selected transaction. On a phone they open below its row. */
  detail: ReactNode;
}

interface Row {
  entry: Entry;
  operation: string;
  /** The transaction or payment that the entry belongs to. */
  subject: ReactNode;
  badge: string | null;
}

/**
 * Splits what is loaded into the entries to show and the one before them. That one is held back, because its balance is
 * what the oldest entry on the screen started from: the console does not calculate it.
 */
export function splitLoaded(entries: ReturnType<typeof useEntries>, asOf: string | null) {
  const loaded = entries.data?.pages.flatMap((page) => page.items) ?? [];
  const carried = entries.hasNextPage ? (loaded.at(-1) ?? null) : null;
  const shown = carried ? loaded.slice(0, -1) : loaded;
  const until = asOf === null ? Infinity : Date.parse(asOf);
  return { shown: shown.filter((entry) => Date.parse(entry.postedAt) <= until), carried };
}

export function Statement({ account, entries, asOf, mismatches, selected, onSelect, detail }: Props) {
  const narrow = useNarrow();
  const [query, setQuery] = useState('');
  const { shown, carried } = splitLoaded(entries, asOf);
  const { reached, searching } = entries;
  const wanted = query.trim().toLowerCase();
  const matching = wanted === '' ? shown : shown.filter((entry) => searchable(entry).includes(wanted));
  const rows = matching.map((entry) => rowOf(entry, mismatches));
  // Until the pages reach the chosen time, the balance before them is from after it.
  const start = !reached
    ? null
    : carried
      ? { time: carried.postedAt, words: 'Brought forward', balance: carried.balanceAfter }
      : asOf === null || Date.parse(account.openedAt) <= Date.parse(asOf)
        ? { time: account.openedAt, words: 'Account opened', balance: 0 }
        : null;
  const parts = { account, rows, start: wanted === '' ? start : null, selected, onSelect, detail };

  return (
    <section className="statement" aria-labelledby="statement">
      <div className="statement-head">
        <h2 id="statement" className="section-title">
          Statement
        </h2>
        <input
          type="search"
          className="control"
          aria-label="Filter the loaded entries"
          placeholder="Filter the loaded entries"
          autoCapitalize="none"
          enterKeyHint="search"
          value={query}
          onChange={(event) => {
            setQuery(event.target.value);
          }}
        />
      </div>
      {!entries.data || searching ? (
        entries.error ? (
          <QueryFailed error={entries.error} retry={entries.refetch} what="the statement" />
        ) : (
          <SkeletonRows rows={10} what="the statement" />
        )
      ) : (
        <>
          {narrow ? <EntryList {...parts} /> : <EntryTable {...parts} />}
          <p className="statement-end soft" role="status">
            {wanted !== ''
              ? `${countOf(rows.length, 'entry', 'entries')} of the ${shown.length} loaded ${rows.length === 1 ? 'matches' : 'match'}.${carried ? ' Earlier entries are not searched.' : ''}`
              : shown.length === 0
                ? asOf === null
                  ? 'No entries yet.'
                  : !reached
                    ? 'No entry from before this time is loaded yet. Load earlier entries.'
                    : 'There was no entry at this time.'
                : ''}
          </p>
          <LoadMore query={entries}>Load earlier entries</LoadMore>
        </>
      )}
    </section>
  );
}

type ListProps = Pick<Props, 'account' | 'selected' | 'onSelect' | 'detail'> & {
  rows: Row[];
  start: { time: string; words: string; balance: number } | null;
};

function EntryTable({ account, rows, start, selected, onSelect }: ListProps) {
  const { currency } = account;
  return (
    <table className="table entries">
      <thead>
        <tr>
          <th scope="col">Posted, UTC</th>
          <th scope="col">Operation</th>
          <th scope="col">Entry</th>
          <th scope="col" className="number">
            Amount
          </th>
          <th scope="col" className="number">
            Balance
          </th>
        </tr>
      </thead>
      <tbody>
        {rows.map(({ entry, operation, subject, badge }) => (
          <tr key={entry.entryId} className="row-target" data-selected={entry.transactionId === selected}>
            <th scope="row">
              <button
                type="button"
                className="row-main entry-pick"
                aria-pressed={entry.transactionId === selected}
                aria-label={`Show both sides of ${operation} ${entry.transactionId}, ${formatTime(entry.postedAt)}`}
                onClick={() => {
                  onSelect(entry.transactionId);
                }}
              >
                {formatTime(entry.postedAt)}
              </button>
            </th>
            <td>
              <strong>{operation}</strong> {subject} {badge !== null && <span className="tag">{badge}</span>}
            </td>
            <td className="soft">#{entry.entryId}</td>
            <td className="number strong">{formatMinor(entry.amount, currency, true)}</td>
            <td className="number">{formatMinor(entry.balanceAfter, currency)}</td>
          </tr>
        ))}
        {start && (
          <tr>
            <th scope="row">{formatTime(start.time)}</th>
            <td>{start.words}</td>
            <td />
            <td />
            <td className="number">{formatMinor(start.balance, currency)}</td>
          </tr>
        )}
      </tbody>
    </table>
  );
}

function EntryList({ account, rows, start, selected, onSelect, detail }: ListProps) {
  const { currency } = account;
  return (
    <ul className="entry-list">
      {rows.map(({ entry, operation, badge }) => {
        const open = entry.transactionId === selected;
        return (
          <li key={entry.entryId}>
            <button
              type="button"
              className="entry-row"
              aria-expanded={open}
              onClick={() => {
                onSelect(open ? null : entry.transactionId);
              }}
            >
              <span className="list-text">
                <strong>{operation}</strong> {badge !== null && <span className="tag">{badge}</span>}
                <small>{subjectId(entry)}</small>
                <small>{formatTime(entry.postedAt)}</small>
              </span>
              <span className="entry-numbers">
                <strong>{formatMinor(entry.amount, currency, true)}</strong>
                <small>{formatMinor(entry.balanceAfter, currency)}</small>
              </span>
              <span className="entry-chevron">
                <Icon name="chevron" size={18} />
              </span>
            </button>
            {open && <div className="entry-detail">{detail}</div>}
          </li>
        );
      })}
      {start && (
        <li className="entry-row entry-start">
          <span className="list-text">
            {start.words}
            <small>{formatTime(start.time)}</small>
          </span>
          <span className="entry-numbers">{formatMinor(start.balance, currency)}</span>
        </li>
      )}
    </ul>
  );
}

function rowOf(entry: Entry, mismatches: Mismatch[]): Row {
  const mismatch = mismatches.find((candidate) => candidate.transactionId === entry.transactionId);
  return {
    entry,
    operation: operationOf(entry),
    subject:
      entry.paymentId === null ? (
        subjectId(entry)
      ) : (
        <Link to={`/payments/${entry.paymentId}`}>{entry.paymentId}</Link>
      ),
    badge: mismatch ? badgeOf(mismatch) : null,
  };
}

function operationOf({ kind, amount }: Entry): string {
  switch (kind) {
    case 'DEPOSIT':
      return 'Deposit';
    case 'WITHDRAWAL':
      return 'Withdrawal';
    case 'TRANSFER':
      return amount < 0 ? 'Transfer out' : 'Transfer in';
    case 'REVERSAL':
      return 'Reversal';
    case 'CAPTURE':
      return 'Capture';
    case 'REFUND':
      return 'Refund';
  }
}

function subjectId({ transactionId, paymentId, reverses }: Entry): string {
  if (reverses !== null) return `of ${reverses}`;
  return paymentId ?? transactionId;
}

function searchable(entry: Entry): string {
  const { transactionId, entryId, reference } = entry;
  return `${operationOf(entry)} ${subjectId(entry)} ${transactionId} #${entryId} ${reference ?? ''}`.toLowerCase();
}
