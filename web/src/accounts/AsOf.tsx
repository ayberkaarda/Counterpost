import { type SubmitEvent, useId, useState } from 'react';
import { dayOf, formatTime } from '../ui/time';

const DAY = 24 * 3600 * 1000;

interface Props {
  /** The time of the numbers on the page when they are current. */
  now: number;
  /** The chosen time as the service reads it, or null for now. */
  value: string | null;
  onChange: (asOf: string | null) => void;
}

/** Chooses the moment whose balance is shown: now, the start of one of the last days, or any UTC time. */
export function AsOf({ now, value, onChange }: Props) {
  const id = useId();
  const midnight = Date.parse(dayOf(now));
  const starts = [0, 1, 2].map((days) => new Date(midnight - days * DAY).toISOString().slice(0, 19) + 'Z');
  const [typing, setTyping] = useState(value !== null && !starts.includes(value));
  const other = typing || (value !== null && !starts.includes(value));

  const show = (event: SubmitEvent<HTMLFormElement>) => {
    event.preventDefault();
    const time = new FormData(event.currentTarget).get('time');
    if (typeof time === 'string' && time !== '') onChange(`${time.length === 16 ? `${time}:00` : time}Z`);
  };

  return (
    <div className="as-of">
      <label htmlFor={id}>As of</label>
      <select
        id={id}
        className="control"
        value={other ? 'other' : (value ?? 'now')}
        onChange={(event) => {
          const chosen = event.target.value;
          setTyping(chosen === 'other');
          if (chosen !== 'other') onChange(chosen === 'now' ? null : chosen);
        }}
      >
        <option value="now">Now, {formatTime(now)}</option>
        {starts.map((start) => (
          <option key={start} value={start}>
            {formatTime(start)}
          </option>
        ))}
        <option value="other">Another time…</option>
      </select>
      {other && (
        <form className="as-of-other" onSubmit={show}>
          <input
            className="control"
            type="datetime-local"
            name="time"
            step={1}
            required
            aria-label="Time in UTC"
            max={new Date(now).toISOString().slice(0, 19)}
            defaultValue={(value ?? starts[0] ?? '').replace('Z', '')}
          />
          <span className="soft">UTC</span>
          <button type="submit" className="button">
            Show
          </button>
        </form>
      )}
    </div>
  );
}
