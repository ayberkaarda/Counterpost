import { type InputHTMLAttributes, type ReactNode, type RefObject, useId, useRef, useState } from 'react';
import { formatMinor, parseAmount } from '../money/money';
import { Icon } from '../ui/Icon';

interface FieldProps extends InputHTMLAttributes<HTMLInputElement> {
  label: string;
  error?: string | null;
  hint?: ReactNode;
  /** Stands next to the input. */
  beside?: ReactNode;
  inputRef?: RefObject<HTMLInputElement | null>;
}

/** An input with its label and one line below it, which holds either the hint or what is wrong. */
export function Field({ label, error = null, hint, beside, inputRef, className = '', ...input }: FieldProps) {
  const id = useId();
  return (
    <div className="field">
      <label className="field-label" htmlFor={id}>
        {label}
      </label>
      <div className="field-row">
        <input
          {...input}
          id={id}
          ref={inputRef}
          className={`control ${className}`}
          aria-invalid={error !== null}
          aria-describedby={`${id}-hint`}
        />
        {beside}
      </div>
      {(hint !== undefined || error !== null) && (
        <p id={`${id}-hint`} className="field-hint" aria-live="polite">
          {error === null ? (
            hint
          ) : (
            <span className="field-error">
              <Icon name="error" size={18} />
              {error}
            </span>
          )}
        </p>
      )}
    </div>
  );
}

interface Limit {
  minor: number;
  /** What to say when the amount is above it. */
  over: string;
}

/** The state of an amount that a person types. `minor` is null until it is an exact amount within the limit. */
export function useAmount(currency: string, limit?: Limit, initial = '') {
  const [text, setText] = useState(initial);
  const [error, setError] = useState<string | null>(null);
  const input = useRef<HTMLInputElement>(null);

  const problemOf = (value: string) => {
    const amount = parseAmount(value, currency);
    if (amount === null) return `Enter an amount like ${formatMinor(12000, currency)}.`;
    return limit && amount > limit.minor ? limit.over : null;
  };
  const minor = problemOf(text) === null ? parseAmount(text, currency) : null;

  return {
    text,
    minor,
    error,
    input,
    change: (value: string) => {
      setText(value);
      setError(null);
    },
    /** On leaving the field: complain, or write the amount the way the console writes it. */
    leave: () => {
      if (text.trim() === '') return;
      setError(problemOf(text));
      const amount = parseAmount(text, currency);
      if (amount !== null) setText(formatMinor(amount, currency));
    },
    /** On sending: the amount, or null after complaining. */
    check: () => {
      setError(problemOf(text));
      if (minor === null) input.current?.focus();
      return minor;
    },
  };
}

interface AmountFieldProps {
  label: string;
  amount: ReturnType<typeof useAmount>;
  currency: string;
  hint: string;
  beside?: ReactNode;
}

export function AmountField({ label, amount, currency, hint, beside }: AmountFieldProps) {
  return (
    <Field
      label={`${label}, ${currency}`}
      className="field-amount"
      type="text"
      inputMode="decimal"
      enterKeyHint="done"
      autoComplete="off"
      placeholder={formatMinor(0, currency)}
      value={amount.text}
      onChange={(event) => {
        amount.change(event.target.value);
      }}
      onBlur={amount.leave}
      inputRef={amount.input}
      error={amount.error}
      hint={hint}
      beside={beside}
    />
  );
}

/** A free text that the ledger keeps with the transaction. */
export function ReferenceField({ value, onChange }: { value: string; onChange: (value: string) => void }) {
  return (
    <Field
      label="Reference, optional"
      type="text"
      maxLength={140}
      autoComplete="off"
      value={value}
      onChange={(event) => {
        onChange(event.target.value);
      }}
    />
  );
}

/** The service refuses an empty reference, so it is left out. */
export function referenceOf(text: string): { reference?: string } {
  const reference = text.trim();
  return reference === '' ? {} : { reference };
}
