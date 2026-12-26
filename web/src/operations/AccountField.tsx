import { useEffect, useId, useRef, useState } from 'react';
import { type Account, useAccount, useAccounts } from '../api/queries';
import { Refused } from '../api/client';
import { Field } from './fields';

const ACCOUNT_ID = /^[A-Z0-9][A-Z0-9-]{2,31}$/;

/** The other account of a transfer or payment. It must exist and fit before anything can be sent. */
export function useOtherAccount(from: Account) {
  const [text, setText] = useState('');
  const [asked, setAsked] = useState('');
  const [insisted, setInsisted] = useState(false);
  const input = useRef<HTMLInputElement>(null);
  const id = text.trim().toUpperCase();

  // Looked up when the person pauses, not for every letter.
  useEffect(() => {
    const timer = setTimeout(() => {
      setAsked(id);
    }, 300);
    return () => {
      clearTimeout(timer);
    };
  }, [id]);
  const found = useAccount(asked, ACCOUNT_ID.test(asked));
  const answered = asked === id ? found : { data: undefined, error: null };

  let error: string | null = null;
  if (id === '') error = insisted ? 'Enter the ID of an account.' : null;
  else if (!ACCOUNT_ID.test(id)) error = insisted ? 'An ID has 3 to 32 letters, digits or hyphens.' : null;
  else if (id === from.id) error = 'This is the account the money comes from.';
  else if (answered.error instanceof Refused && answered.error.status === 404)
    error = `There is no account ${id}.`;
  else if (answered.error) error = 'The account could not be checked. Try again.';
  else if (answered.data?.type === 'SYSTEM') error = 'This account belongs to the system.';
  else if (answered.data && answered.data.currency !== from.currency)
    error = `This account is in ${answered.data.currency}, not in ${from.currency}.`;

  const account = error === null && answered.data?.id === id ? answered.data : null;
  return {
    text,
    error,
    account,
    input,
    change: (value: string) => {
      setText(value);
      setInsisted(false);
    },
    check: () => {
      setInsisted(true);
      if (!account) input.current?.focus();
      return account;
    },
  };
}

interface Props {
  label: string;
  from: Account;
  other: ReturnType<typeof useOtherAccount>;
}

export function AccountField({ label, from, other }: Props) {
  const list = useId();
  const accounts = useAccounts(200);
  const suggestions = (accounts.data?.pages[0]?.items ?? []).filter(
    (account) => account.type === 'CUSTOMER' && account.currency === from.currency && account.id !== from.id,
  );
  return (
    <>
      <Field
        label={label}
        type="text"
        list={list}
        autoComplete="off"
        autoCapitalize="characters"
        spellCheck={false}
        placeholder="CUST-0000"
        value={other.text}
        onChange={(event) => {
          other.change(event.target.value);
        }}
        inputRef={other.input}
        error={other.error}
        hint={other.account?.name ?? 'The name appears here when the account exists.'}
      />
      <datalist id={list}>
        {suggestions.map((account) => (
          <option key={account.id} value={account.id}>
            {account.name}
          </option>
        ))}
      </datalist>
    </>
  );
}
