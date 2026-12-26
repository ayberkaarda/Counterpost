import { type SubmitEvent, useEffect, useId, useRef } from 'react';
import { Link, useSearchParams } from 'react-router';
import { type Payment, type PaymentFilter, usePayments } from '../api/queries';
import { useTitle } from '../app/console';
import { formatMinor } from '../money/money';
import { LoadMore } from '../ui/LoadMore';
import { Message } from '../ui/Message';
import { QueryFailed } from '../ui/QueryFailed';
import { SkeletonRows } from '../ui/SkeletonRows';
import { type Part, Split } from '../ui/Split';
import { formatTime } from '../ui/time';
import { useNarrow } from '../ui/useNarrow';
import './PaymentsPage.css';

const STATUS_WORDS: Record<Payment['status'], string> = {
  AUTHORIZED: 'On hold',
  CAPTURED: 'Captured',
  VOIDED: 'Voided',
  EXPIRED: 'Expired',
};

function isStatus(value: string | null): value is Payment['status'] {
  return value !== null && value in STATUS_WORDS;
}

export function PaymentsPage() {
  useTitle('Payments');
  const [search, setSearch] = useSearchParams();
  // One of both. A payer is an account too, but the list then leaves out what it is paid.
  const payer = search.get('payer') ?? '';
  const side = payer === '' ? 'account' : 'payer';
  const account = payer === '' ? (search.get('account') ?? '') : payer;
  const status = search.get('status');
  const filter: PaymentFilter = {
    ...(account === '' ? {} : { [side]: account }),
    ...(isStatus(status) ? { status } : {}),
  };
  const filtered = Object.keys(filter).length > 0;
  const payments = usePayments(filter);
  const narrow = useNarrow();
  const rows = payments.data?.pages.flatMap((page) => page.items);

  return (
    <>
      <div className="page-head payments-head">
        <div>
          <h1 className="page-title">Payments</h1>
          <p className="page-lead">
            A payment holds money first. A capture pays it, a void or the expiry gives it back.
          </p>
        </div>
        <Filters
          key={side}
          side={side}
          account={account}
          status={isStatus(status) ? status : ''}
          onChange={(next) => {
            setSearch(next);
          }}
        />
      </div>
      {side === 'payer' && (
        <p className="payments-side">
          Only payments that <strong>{payer}</strong> pays are listed.{' '}
          <Link to={`/payments?${new URLSearchParams({ account, ...(isStatus(status) ? { status } : {}) })}`}>
            List what it is paid too
          </Link>
        </p>
      )}
      {rows === undefined ? (
        payments.error ? (
          <QueryFailed
            error={payments.error}
            retry={payments.refetch}
            what={account === '' ? 'the list of payments' : `account ${account}`}
          />
        ) : (
          <SkeletonRows rows={10} what="payments" />
        )
      ) : rows.length === 0 ? (
        filtered ? (
          <Message title="No payment matches">
            <p>Choose another account or status.</p>
            <button
              type="button"
              className="button"
              onClick={() => {
                setSearch({});
              }}
            >
              Show all payments
            </button>
          </Message>
        ) : (
          <Message title="No payments yet">
            <p>Open an account and authorize a payment there.</p>
          </Message>
        )
      ) : narrow ? (
        <PaymentList payments={rows} />
      ) : (
        <PaymentTable payments={rows} />
      )}
      <LoadMore query={payments}>Load earlier payments</LoadMore>
    </>
  );
}

interface FiltersProps {
  side: 'account' | 'payer';
  account: string;
  status: Payment['status'] | '';
  onChange: (search: Record<string, string>) => void;
}

/** The filter is part of the address, so a filtered list can be bookmarked and survives a reload. */
function Filters({ side, account, status, onChange }: FiltersProps) {
  const id = useId();
  const accountInput = useRef<HTMLInputElement>(null);
  // The address can change without this form, for example with the back button.
  useEffect(() => {
    if (accountInput.current) accountInput.current.value = account;
  }, [account]);
  const apply = (form: HTMLFormElement) => {
    const search: Record<string, string> = {};
    for (const [name, value] of new FormData(form)) {
      if (typeof value === 'string' && value.trim() !== '') search[name] = value.trim().toUpperCase();
    }
    onChange(search);
  };
  return (
    <form
      className="payments-filter"
      role="search"
      onSubmit={(event: SubmitEvent<HTMLFormElement>) => {
        event.preventDefault();
        apply(event.currentTarget);
      }}
    >
      <label htmlFor={`${id}-account`}>{side === 'payer' ? 'Payer' : 'Account'}</label>
      <input
        ref={accountInput}
        id={`${id}-account`}
        name={side}
        type="search"
        className="control"
        placeholder={side === 'payer' ? 'Payer ID' : 'Payer or payee ID'}
        autoCapitalize="characters"
        autoComplete="off"
        spellCheck={false}
        pattern="[A-Za-z0-9][A-Za-z0-9\-]{2,31}"
        title="An account ID has 3 to 32 letters, digits or hyphens."
        defaultValue={account}
      />
      <label htmlFor={`${id}-status`}>Status</label>
      <select
        id={`${id}-status`}
        name="status"
        className="control"
        value={status}
        onChange={(event) => {
          const { form } = event.currentTarget;
          if (form?.reportValidity()) apply(form);
        }}
      >
        <option value="">Any</option>
        {Object.entries(STATUS_WORDS).map(([value, words]) => (
          <option key={value} value={value}>
            {words}
          </option>
        ))}
      </select>
      <button type="submit" className="button">
        Filter
      </button>
    </form>
  );
}

function PaymentTable({ payments }: { payments: Payment[] }) {
  return (
    <table className="table payments">
      <thead>
        <tr>
          <th scope="col">Authorized, UTC</th>
          <th scope="col">Payment</th>
          <th scope="col">Payer</th>
          <th scope="col">Payee</th>
          <th scope="col">Status</th>
          <th scope="col">
            <span className="visually-hidden">Split</span>
          </th>
          <th scope="col" className="number">
            Amount
          </th>
          <th scope="col" className="number">
            Net paid
          </th>
          <th scope="col">
            <span className="visually-hidden">Currency</span>
          </th>
        </tr>
      </thead>
      <tbody>
        {payments.map((payment) => (
          <tr key={payment.id} className="row-target">
            <td>{formatTime(payment.authorizedAt)}</td>
            <th scope="row">
              <Link className="row-main" to={`/payments/${payment.id}`}>
                {payment.id}
              </Link>
            </th>
            <td>{payment.payerAccountId}</td>
            <td>{payment.payeeAccountId}</td>
            <td>{STATUS_WORDS[payment.status]}</td>
            <td>
              <PaymentSplit payment={payment} />
            </td>
            <td className="number strong">{formatMinor(payment.amount, payment.currency)}</td>
            <td className="number">{formatMinor(payment.refundable, payment.currency)}</td>
            <td className="soft">{payment.currency}</td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}

function PaymentList({ payments }: { payments: Payment[] }) {
  return (
    <ul className="list">
      {payments.map((payment) => (
        <li key={payment.id} className="row-target">
          <span className="list-text">
            <Link className="row-main" to={`/payments/${payment.id}`}>
              {payment.id}
            </Link>
            <small>
              {payment.payerAccountId} pays {payment.payeeAccountId}
            </small>
            <small>{formatTime(payment.authorizedAt)}</small>
          </span>
          <span className="list-number">
            <strong>
              {formatMinor(payment.amount, payment.currency)} {payment.currency}
            </strong>
            <small>{STATUS_WORDS[payment.status]}</small>
            <PaymentSplit payment={payment} />
          </span>
        </li>
      ))}
    </ul>
  );
}

/** The same areas as on the page of the payment: what the payee has, and what went back or was never taken. */
function PaymentSplit({ payment }: { payment: Payment }) {
  const { status, amount, refundable } = payment;
  const parts: Part[] =
    status === 'AUTHORIZED'
      ? [{ share: 1, tone: 'held', label: 'On hold' }]
      : [
          { share: refundable, tone: 'paid', label: 'Paid' },
          { share: amount - refundable, tone: 'available', label: 'Available again' },
        ];
  return (
    <div className="split-small">
      <Split parts={parts.filter((part) => part.share > 0)} />
    </div>
  );
}
