import { useRef, useState } from 'react';
import { type Outcome, outcome } from '../api/client';
import type { Account } from '../api/queries';
import { useConsole } from '../app/console';
import { Field } from '../operations/fields';
import { OperationDialog } from '../operations/OperationDialog';

const CURRENCIES = ['EUR', 'USD', 'GBP', 'CHF', 'SEK', 'NOK', 'DKK', 'PLN', 'CZK', 'TRY', 'JPY', 'KWD'];
const NEW_ID = /^(?!SYS-)[A-Z0-9][A-Z0-9-]{2,31}$/;

interface Props {
  onDone: (outcome: Outcome<Account>) => void;
  onClose: () => void;
}

export function OpenAccountDialog({ onDone, onClose }: Props) {
  const { api } = useConsole();
  const [name, setName] = useState('');
  const [text, setText] = useState('');
  const [currency, setCurrency] = useState('EUR');
  const [checked, setChecked] = useState(false);
  const nameInput = useRef<HTMLInputElement>(null);
  const idInput = useRef<HTMLInputElement>(null);
  const id = text.trim().toUpperCase();
  const named = name.trim() !== '';
  const identified = NEW_ID.test(id);

  return (
    <OperationDialog
      title="Open an account"
      lead="It starts with a balance of zero."
      notDone="Not opened"
      action={identified ? `Open ${id}` : 'Open'}
      acting="Opening…"
      deed={`open the account ${id}`}
      once="the account can be opened only once"
      where="the list of accounts"
      read={() => {
        setChecked(true);
        if (!named) nameInput.current?.focus();
        else if (!identified) idInput.current?.focus();
        return named && identified ? { id, currency, name: name.trim() } : null;
      }}
      send={(body, key) =>
        outcome(api.POST('/v1/accounts', { params: { header: { 'Idempotency-Key': key } }, body }))
      }
      onDone={onDone}
      onClose={onClose}
    >
      <div className="dialog-fields">
        <Field
          label="Name"
          type="text"
          maxLength={100}
          autoComplete="off"
          value={name}
          onChange={(event) => {
            setName(event.target.value);
          }}
          inputRef={nameInput}
          error={checked && !named ? 'Enter a name.' : null}
        />
        <Field
          label="Account ID"
          type="text"
          maxLength={32}
          autoComplete="off"
          autoCapitalize="characters"
          spellCheck={false}
          placeholder="CUST-0000"
          value={text}
          onChange={(event) => {
            setText(event.target.value);
          }}
          inputRef={idInput}
          hint="3 to 32 letters, digits or hyphens. It cannot be changed later."
          error={
            checked && !identified
              ? 'Use 3 to 32 letters, digits or hyphens, and do not start with SYS-.'
              : null
          }
        />
        <label className="field">
          <span className="field-label">Currency</span>
          <span className="field-row">
            <select
              className="control"
              value={currency}
              onChange={(event) => {
                setCurrency(event.target.value);
              }}
            >
              {CURRENCIES.map((code) => (
                <option key={code}>{code}</option>
              ))}
            </select>
          </span>
        </label>
      </div>
      <div className="dialog-words">
        <p>
          {named && identified
            ? `${id} is opened for ${name.trim()} in ${currency}. No money moves.`
            : 'Nothing is sent until the name and the ID are right.'}
        </p>
        <p className="soft">An account cannot be closed or renamed.</p>
      </div>
    </OperationDialog>
  );
}
