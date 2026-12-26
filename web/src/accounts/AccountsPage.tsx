import { useState } from 'react';
import { Link, useNavigate } from 'react-router';
import { type Account, useAccounts } from '../api/queries';
import { useConsole, useTitle } from '../app/console';
import { formatMinor } from '../money/money';
import { LoadMore } from '../ui/LoadMore';
import { Message } from '../ui/Message';
import { QueryFailed } from '../ui/QueryFailed';
import { SkeletonRows } from '../ui/SkeletonRows';
import { type Part, Split } from '../ui/Split';
import { useNarrow } from '../ui/useNarrow';
import { OpenAccountDialog } from './OpenAccountDialog';
import './AccountsPage.css';

export function AccountsPage() {
  useTitle('Accounts');
  const { session } = useConsole();
  const navigate = useNavigate();
  const accounts = useAccounts();
  const narrow = useNarrow();
  const [opening, setOpening] = useState(false);
  const rows = accounts.data?.pages.flatMap((page) => page.items);

  return (
    <>
      <div className="page-head accounts-head">
        <div>
          <h1 className="page-title">Accounts</h1>
          <p className="page-lead">Available is posted less what is on hold.</p>
        </div>
        {session.can('ledger:write') && (
          <button
            type="button"
            className="button full-on-phone"
            onClick={() => {
              setOpening(true);
            }}
          >
            Open an account
          </button>
        )}
      </div>
      {rows === undefined ? (
        accounts.error ? (
          <QueryFailed error={accounts.error} retry={accounts.refetch} what="the list of accounts" />
        ) : (
          <SkeletonRows rows={10} what="accounts" />
        )
      ) : rows.length === 0 ? (
        <Message title="No accounts yet">
          <p>The first account will appear here when it is opened.</p>
        </Message>
      ) : narrow ? (
        <AccountList accounts={rows} />
      ) : (
        <AccountTable accounts={rows} />
      )}
      <LoadMore query={accounts}>Load more accounts</LoadMore>
      {opening && (
        <OpenAccountDialog
          onDone={({ data, repeated }) => {
            void navigate(`/accounts/${data.id}`, {
              state: `Opened ${data.id}.${repeated ? ' Sent twice, opened once.' : ''}`,
            });
          }}
          onClose={() => {
            setOpening(false);
          }}
        />
      )}
    </>
  );
}

function AccountTable({ accounts }: { accounts: Account[] }) {
  return (
    <table className="table accounts">
      <thead>
        <tr>
          <th scope="col">Name</th>
          <th scope="col">Account</th>
          <th scope="col">Currency</th>
          <th scope="col">
            <span className="visually-hidden">Split</span>
          </th>
          <th scope="col" className="number">
            <span aria-hidden="true" className="swatch tone-available" />
            Available
          </th>
          <th scope="col" className="number">
            <span aria-hidden="true" className="swatch tone-held" />
            Held
          </th>
          <th scope="col" className="number">
            Posted
          </th>
        </tr>
      </thead>
      <tbody>
        {accounts.map((account) => (
          <tr key={account.id} className="row-target">
            <th scope="row">
              <Link className="row-main" to={`/accounts/${account.id}`}>
                {account.name}
              </Link>
              {account.type === 'SYSTEM' && <span className="soft"> System</span>}
            </th>
            <td>{account.id}</td>
            <td className="soft">{account.currency}</td>
            <td>
              <AccountSplit account={account} />
            </td>
            <td className="number strong">{formatMinor(account.available, account.currency)}</td>
            <td className="number">{formatMinor(account.held, account.currency)}</td>
            <td className="number">{formatMinor(account.posted, account.currency)}</td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}

function AccountList({ accounts }: { accounts: Account[] }) {
  return (
    <ul className="list">
      {accounts.map((account) => (
        <li key={account.id} className="row-target">
          <span className="list-text">
            <Link className="row-main" to={`/accounts/${account.id}`}>
              {account.name}
            </Link>
            <small>{account.id}</small>
          </span>
          <span className="list-number">
            <strong>
              {formatMinor(account.available, account.currency)} {account.currency}
            </strong>
            <small>
              {account.held > 0
                ? `${formatMinor(account.held, account.currency)} on hold`
                : account.type === 'SYSTEM'
                  ? 'posted'
                  : 'available'}
            </small>
          </span>
        </li>
      ))}
    </ul>
  );
}

/** The posted balance as a small area, split like the block on the page of the account. */
function AccountSplit({ account }: { account: Account }) {
  if (account.type === 'SYSTEM' || account.posted <= 0) return null;
  const parts: Part[] = [
    { share: account.available, tone: 'available', label: 'Available' },
    { share: account.held, tone: 'held', label: 'Held' },
  ];
  return (
    <div className="split-small">
      <Split parts={parts.filter((part) => part.share > 0)} />
    </div>
  );
}
