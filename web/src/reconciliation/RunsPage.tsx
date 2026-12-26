import { useState } from 'react';
import { Link, useNavigate } from 'react-router';
import { type Run, useRuns } from '../api/queries';
import { useConsole, useTitle } from '../app/console';
import { LoadMore } from '../ui/LoadMore';
import { Message } from '../ui/Message';
import { QueryFailed } from '../ui/QueryFailed';
import { SkeletonRows } from '../ui/SkeletonRows';
import { type Part, Split } from '../ui/Split';
import { formatDay, formatTime } from '../ui/time';
import { useNarrow } from '../ui/useNarrow';
import { UploadDialog } from './UploadDialog';
import { countOf } from './words';
import './RunsPage.css';

export function RunsPage() {
  useTitle('Reconciliation');
  const { session } = useConsole();
  const navigate = useNavigate();
  const runs = useRuns();
  const narrow = useNarrow();
  const [uploading, setUploading] = useState(false);
  const rows = runs.data?.pages.flatMap((page) => page.items);

  return (
    <>
      <div className="page-head runs-head">
        <div>
          <h1 className="page-title">Reconciliation</h1>
          <p className="page-lead">
            Each run compares one settlement file with the ledger. It never changes the ledger.
          </p>
        </div>
        {session.can('reconciliation:write') && (
          <button
            type="button"
            className="button full-on-phone"
            onClick={() => {
              setUploading(true);
            }}
          >
            Compare a settlement file
          </button>
        )}
      </div>
      {rows === undefined ? (
        runs.error ? (
          <QueryFailed error={runs.error} retry={runs.refetch} what="the list of runs" />
        ) : (
          <SkeletonRows rows={5} what="runs" />
        )
      ) : rows.length === 0 ? (
        <Message title="No file was compared yet">
          <p>The result of every settlement file will be listed here.</p>
        </Message>
      ) : narrow ? (
        <RunList runs={rows} />
      ) : (
        <RunTable runs={rows} />
      )}
      <LoadMore query={runs}>Load earlier runs</LoadMore>
      {uploading && (
        <UploadDialog
          onDone={({ data, repeated }) => {
            void navigate(`/reconciliation/${data.id}`, {
              state: `Compared.${repeated ? ' Sent twice, compared once.' : ''}`,
            });
          }}
          onClose={() => {
            setUploading(false);
          }}
        />
      )}
    </>
  );
}

function RunTable({ runs }: { runs: Run[] }) {
  return (
    <table className="table runs">
      <thead>
        <tr>
          <th scope="col">Day</th>
          <th scope="col">Run</th>
          <th scope="col">Compared, UTC</th>
          <th scope="col">
            <span className="visually-hidden">Split</span>
          </th>
          <th scope="col" className="number">
            <span aria-hidden="true" className="swatch tone-paid" />
            Matched
          </th>
          <th scope="col" className="number">
            <span aria-hidden="true" className="swatch tone-held" />
            Mismatches
          </th>
          <th scope="col" className="number">
            File lines
          </th>
        </tr>
      </thead>
      <tbody>
        {runs.map((run) => (
          <tr key={run.id} className="row-target">
            <th scope="row">
              <Link className="row-main" to={`/reconciliation/${run.id}`}>
                {formatDay(run.date)}
              </Link>
            </th>
            <td>{run.id}</td>
            <td>{formatTime(run.createdAt)}</td>
            <td>
              <RunSplit run={run} />
            </td>
            <td className="number">{run.matched.toLocaleString('en')}</td>
            <td className="number strong">{run.mismatchCount.toLocaleString('en')}</td>
            <td className="number">{run.fileLines.toLocaleString('en')}</td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}

function RunList({ runs }: { runs: Run[] }) {
  return (
    <ul className="list">
      {runs.map((run) => (
        <li key={run.id} className="row-target">
          <span className="list-text">
            <Link className="row-main" to={`/reconciliation/${run.id}`}>
              {formatDay(run.date)}
            </Link>
            <small>Compared {formatTime(run.createdAt)}</small>
          </span>
          <span className="list-number">
            <strong>{countOf(run.mismatchCount, 'mismatch', 'mismatches')}</strong>
            <small>{run.matched.toLocaleString('en')} matched</small>
            <RunSplit run={run} />
          </span>
        </li>
      ))}
    </ul>
  );
}

function RunSplit({ run }: { run: Run }) {
  const parts: Part[] = [
    { share: run.matched, tone: 'paid', label: 'Matched' },
    { share: run.mismatchCount, tone: 'held', label: 'Mismatches' },
  ];
  return (
    <div className="split-small">
      <Split parts={parts.filter((part) => part.share > 0)} />
    </div>
  );
}
