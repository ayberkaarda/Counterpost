import { useState } from 'react';
import { useLocation, useParams, useSearchParams } from 'react-router';
import type { Outcome } from '../api/client';
import {
  type Account,
  type Payment,
  type Transaction,
  useAccount,
  useAccountMismatches,
  useBalanceAt,
  useEntries,
  useHolds,
} from '../api/queries';
import { useConsole, useTitle } from '../app/console';
import { formatMinor } from '../money/money';
import { CaptureDialog, VoidDialog } from '../operations/HoldDialogs';
import { AuthorizeDialog, CashDialog, ReverseDialog, TransferDialog } from '../operations/MoneyDialogs';
import { countOf } from '../reconciliation/words';
import { Message } from '../ui/Message';
import { Note } from '../ui/Note';
import { QueryFailed } from '../ui/QueryFailed';
import { useNarrow } from '../ui/useNarrow';
import { AsOf } from './AsOf';
import { BalanceBlock } from './BalanceBlock';
import { type Decision, Holds } from './Holds';
import { SettlementSummary } from './SettlementSummary';
import { splitLoaded, Statement } from './Statement';
import { TransactionDetail } from './TransactionDetail';
import './AccountPage.css';

export function AccountPage() {
  const { id = '' } = useParams();
  useTitle(id);
  const account = useAccount(id);
  // A new page for every account: what was chosen on one must not appear on the next.
  if (account.data) {
    return <AccountView key={id} account={account.data} updatedAt={account.dataUpdatedAt} />;
  }
  return account.error ? (
    <QueryFailed error={account.error} retry={account.refetch} what={`account ${id}`} heading="h1" />
  ) : (
    <>
      <div className="page-head account-head">
        <h1 className="page-title">{id}</h1>
      </div>
      <div className="note" />
      <BalanceBlock balance={null} holds={null} system={false} />
    </>
  );
}

type Dialog =
  | { kind: 'deposit' | 'withdraw' | 'transfer' | 'authorize' }
  | { kind: 'capture' | 'void'; payment: Payment }
  | { kind: 'reverse'; transaction: Transaction };

function AccountView({ account, updatedAt }: { account: Account; updatedAt: number }) {
  const { id, currency } = account;
  const { session } = useConsole();
  const [search, setSearch] = useSearchParams();
  const asOf = search.get('asOf');
  const past = useBalanceAt(id, asOf);
  const holds = useHolds(id);
  const entries = useEntries(id, asOf);
  const mismatches = useAccountMismatches(id);
  const narrow = useNarrow();

  // Where the last page sends a message along, for example "Opened CUST-0417."
  const { state } = useLocation() as { state: unknown };
  const [note, setNote] = useState(typeof state === 'string' ? state : null);
  const [dialog, setDialog] = useState<Dialog | null>(null);
  // What was not sent yet belongs to the present. Going back to it must not bring the dialog back.
  const [dialogAt, setDialogAt] = useState(asOf);
  if (dialogAt !== asOf) {
    setDialogAt(asOf);
    setDialog(null);
  }
  const [decisions, setDecisions] = useState<Decision[]>([]);
  const [chosen, setChosen] = useState<string | null>(null);

  const newest = splitLoaded(entries).shown[0]?.transactionId ?? null;
  const selected = narrow ? chosen : (chosen ?? newest);
  const system = account.type === 'SYSTEM';
  const mayAct = asOf === null && !system && session.can('ledger:write');
  const close = () => {
    setDialog(null);
  };
  const posted = (word: string, { data, repeated }: Outcome<Transaction>) => {
    const own = data.entries.find((entry) => entry.accountId === id);
    if (own) {
      const figure = formatMinor(Math.abs(own.amount), currency);
      setNote(
        `${word} ${figure} ${currency}, entry #${own.id}.${repeated ? ' Sent twice, moved once.' : ''}`,
      );
    }
    setChosen(null);
    close();
  };
  const decide = (decision: Decision) => {
    setDecisions((earlier) => [...earlier, decision]);
    // The hold says it itself. An earlier note could contradict it.
    setNote(null);
    close();
  };

  const detail = selected !== null && (
    <TransactionDetail
      key={selected}
      transactionId={selected}
      account={id}
      mismatch={mismatches.data?.find((mismatch) => mismatch.transactionId === selected)}
      onReverse={
        mayAct
          ? (transaction) => {
              setDialog({ kind: 'reverse', transaction });
            }
          : null
      }
      titled={!narrow}
    />
  );
  // Without the holds it is not known how much room they take, so what follows waits for them.
  const settled = holds.data !== undefined || holds.error !== null;

  return (
    <>
      <div className="page-head account-head">
        <div>
          <h1 className="page-title">{id}</h1>
          <p className="page-lead">
            {account.name}, {system ? 'system' : 'customer'} account in {currency}
          </p>
        </div>
        <div className="account-controls">
          <AsOf
            now={updatedAt}
            value={asOf}
            onChange={(time) => {
              setSearch(time === null ? {} : { asOf: time });
              setNote(null);
              setChosen(null);
            }}
          />
          {mayAct && (
            <div className="account-actions">
              {(['deposit', 'withdraw', 'transfer', 'authorize'] as const).map((kind) => (
                <button
                  key={kind}
                  type="button"
                  className="button"
                  disabled={kind !== 'deposit' && account.available <= 0}
                  onClick={() => {
                    setDialog({ kind });
                  }}
                >
                  {ACTIONS[kind]}
                </button>
              ))}
            </div>
          )}
        </div>
      </div>
      {asOf === null ? (
        <Note text={note} />
      ) : (
        <p className="note">
          This is a past balance.{!system && session.can('ledger:write') && ' Choose “Now” to move money.'}
        </p>
      )}

      {asOf !== null && past.error ? (
        <div className="account-no-balance">
          <QueryFailed error={past.error} retry={past.refetch} what="the balance at this time" />
        </div>
      ) : (
        <BalanceBlock
          balance={asOf === null ? account : (past.data ?? null)}
          holds={asOf === null && holds.data?.complete ? holds.data.holds : null}
          system={system}
        />
      )}
      {!system && (
        <HeldLine
          currency={currency}
          held={asOf === null ? account.held : (past.data?.held ?? null)}
          past={asOf !== null}
          count={holds.data?.holds.length ?? null}
          complete={holds.data?.complete ?? true}
          explain={mayAct}
        />
      )}

      {settled && (
        <>
          {asOf === null && holds.error && !holds.data && (
            <QueryFailed error={holds.error} retry={holds.refetch} what="the list of holds" />
          )}
          {asOf === null && holds.data && (
            <Holds
              account={id}
              holds={holds.data.holds}
              complete={holds.data.complete}
              decisions={decisions}
              onCapture={(payment) => {
                setDialog({ kind: 'capture', payment });
              }}
              onVoid={(payment) => {
                setDialog({ kind: 'void', payment });
              }}
            />
          )}
          <div className="account-ledger">
            <Statement
              account={account}
              entries={entries}
              asOf={asOf}
              mismatches={mismatches.data ?? []}
              selected={selected}
              onSelect={setChosen}
              detail={detail}
            />
            <div className="account-side">
              {!narrow && (
                <section className="transaction-card" aria-label="Selected transaction">
                  {detail ||
                    (entries.data && (
                      <Message title="Nothing to show">
                        <p>The first deposit or transfer will show both of its sides here.</p>
                      </Message>
                    ))}
                </section>
              )}
              <SettlementSummary account={id} currency={currency} />
            </div>
          </div>
        </>
      )}

      {(dialog?.kind === 'deposit' || dialog?.kind === 'withdraw') && (
        <CashDialog
          kind={dialog.kind}
          account={account}
          onDone={(outcome) => {
            posted(dialog.kind === 'deposit' ? 'Deposited' : 'Withdrawn', outcome);
          }}
          onClose={close}
        />
      )}
      {dialog?.kind === 'transfer' && (
        <TransferDialog
          account={account}
          onDone={(outcome) => {
            posted('Transferred', outcome);
          }}
          onClose={close}
        />
      )}
      {dialog?.kind === 'authorize' && (
        <AuthorizeDialog
          account={account}
          onDone={({ data, repeated }) => {
            setNote(
              `${formatMinor(data.amount, currency)} ${currency} is on hold for ${data.payeeAccountId}.${repeated ? ' Sent twice, held once.' : ''}`,
            );
            close();
          }}
          onClose={close}
        />
      )}
      {dialog?.kind === 'reverse' && (
        <ReverseDialog
          transaction={dialog.transaction}
          onDone={(outcome) => {
            posted('Reversed', outcome);
          }}
          onClose={close}
        />
      )}
      {dialog?.kind === 'capture' && (
        <CaptureDialog
          payment={dialog.payment}
          onDone={({ data, repeated }) => {
            decide({ payment: data, word: 'Captured', note: captureNote(data, repeated) });
          }}
          onClose={close}
        />
      )}
      {dialog?.kind === 'void' && (
        <VoidDialog
          payment={dialog.payment}
          onDone={({ data, repeated }) => {
            decide({
              payment: data,
              word: 'Voided',
              note: repeated ? 'Sent twice, released once.' : 'Available again. No entry was needed.',
            });
          }}
          onClose={close}
        />
      )}
    </>
  );
}

const ACTIONS = {
  deposit: 'Deposit',
  withdraw: 'Withdraw',
  transfer: 'Transfer',
  authorize: 'Authorize payment',
};

function captureNote({ amount, captured, currency, payeeAccountId }: Payment, repeated: boolean): string {
  if (repeated) return 'Sent twice, moved once.';
  if (captured === amount) return `Paid to ${payeeAccountId}.`;
  return `The rest of ${formatMinor(amount, currency)} is available again.`;
}

interface HeldLineProps {
  currency: string;
  held: number | null;
  past: boolean;
  count: number | null;
  /** False if there are more holds than the service returned. */
  complete: boolean;
  explain: boolean;
}

function HeldLine({ currency, held, past, count, complete, explain }: HeldLineProps) {
  if (held === null) return <p className="account-held soft">&nbsp;</p>;
  if (held === 0) {
    return (
      <p className="account-held soft">
        {past
          ? 'Nothing was on hold at this time.'
          : 'Nothing is on hold. All of the posted balance is available.'}
      </p>
    );
  }
  const payments = count ? ` for ${complete ? '' : 'more than '}${countOf(count, 'payment')}` : '';
  return (
    <p className="account-held soft">
      <strong>{formatMinor(held, currency)}</strong>{' '}
      {past
        ? 'was on hold at this time.'
        : `is on hold${payments}.${explain ? ' Capture pays the payee, void gives the money back.' : ''}`}
    </p>
  );
}
