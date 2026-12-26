import { useId, useRef, useState } from 'react';
import type { Done } from '../operations/commands';
import { Field } from '../operations/fields';
import { OperationDialog } from '../operations/OperationDialog';
import { Icon } from '../ui/Icon';
import { dayOf, formatDay } from '../ui/time';
import './UploadDialog.css';

const MOST_BYTES = 10 * 1024 * 1024;

interface Props {
  onDone: (outcome: Done<'compare'>) => void;
  onClose: () => void;
}

export function UploadDialog({ onDone, onClose }: Props) {
  const id = useId();
  const input = useRef<HTMLInputElement>(null);
  const [today] = useState(() => dayOf(Date.now()));
  const [date, setDate] = useState(today);
  const [file, setFile] = useState<{ name: string; text: string } | null>(null);
  const [reading, setReading] = useState(false);
  const latest = useRef<File>(undefined);
  const [problem, setProblem] = useState<string | null>(null);
  const dateProblem =
    date === '' ? 'Choose the day of the file.' : date > today ? 'This day is in the future.' : null;

  const choose = async (chosen: File | undefined) => {
    if (!chosen) return;
    latest.current = chosen;
    const tooLarge = chosen.size > MOST_BYTES;
    setFile(null);
    setProblem(tooLarge ? 'The file is larger than 10 MB.' : null);
    setReading(!tooLarge);
    if (tooLarge) return;
    const text = await chosen.text().catch(() => null);
    // Another file was chosen while this one was read.
    if (latest.current !== chosen) return;
    setReading(false);
    if (text === null) setProblem('The file cannot be read. Choose it again.');
    else setFile({ name: chosen.name, text });
  };

  return (
    <OperationDialog
      kind="compare"
      target=""
      title="Compare a settlement file"
      lead="The file is compared with the ledger of one UTC day."
      notDone="Not compared"
      action="Compare"
      acting="Comparing…"
      deed={`compare ${file?.name ?? 'the file'}`}
      once="the comparison is stored only once"
      where={{ name: 'the list of runs', path: '/reconciliation' }}
      complete={!reading}
      read={() => {
        if (file === null) {
          setProblem((earlier) => earlier ?? 'Choose a file.');
          input.current?.focus();
        }
        return file === null || dateProblem !== null ? null : { date, text: file.text };
      }}
      onDone={onDone}
      onClose={onClose}
    >
      <div className="dialog-fields">
        <Field
          label="Day, UTC"
          type="date"
          max={today}
          value={date}
          onChange={(event) => {
            setDate(event.target.value);
          }}
          error={dateProblem}
        />
        <div className="field">
          <span className="field-label" id={`${id}-label`}>
            Settlement file, CSV
          </span>
          <div className="field-row upload">
            <input
              ref={input}
              id={id}
              type="file"
              accept=".csv,text/csv"
              className="visually-hidden"
              aria-labelledby={`${id}-label`}
              aria-describedby={`${id}-hint`}
              aria-invalid={problem !== null}
              onChange={(event) => void choose(event.target.files?.[0])}
            />
            <label className="button upload-button" htmlFor={id}>
              {file ? 'Choose another file' : 'Choose a file'}
            </label>
            {reading ? (
              <span className="soft">Reading the file…</span>
            ) : (
              file && <span className="upload-name">{file.name}</span>
            )}
          </div>
          <p id={`${id}-hint`} className="field-hint" aria-live="polite">
            {problem === null ? (
              <>
                First line: <span className="mono">line_id,transaction_id,amount,currency</span>
              </>
            ) : (
              <span className="field-error">
                <Icon name="error" size={18} />
                {problem}
              </span>
            )}
          </p>
        </div>
      </div>
      <div className="dialog-words">
        <p>
          {file === null || dateProblem !== null
            ? 'Nothing is sent until the day and the file are chosen.'
            : `${file.name} is compared with the deposits, withdrawals and their reversals of ${formatDay(date)}.`}
        </p>
        <p className="soft">The ledger is not changed, whatever the result is.</p>
      </div>
    </OperationDialog>
  );
}
