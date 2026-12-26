import './Split.css';

export interface Part {
  /** The size of the area. Only the ratio between the parts of one bar matters. */
  share: number;
  tone: 'paid' | 'available' | 'held' | 'gone' | 'empty';
  label: string;
  /** The label where there is little room. */
  short?: string;
  /** What is written next to the label. A part without a figure has no number in the API. */
  figure?: string;
}

/** An amount as an area. The words are next to it, so the bar itself is hidden from screen readers. */
export function Split({ parts }: { parts: Part[] }) {
  return (
    <div className="split" aria-hidden="true">
      {parts.map((part) => (
        <div key={part.label} className={`split-part tone-${part.tone}`} style={{ flexGrow: part.share }} />
      ))}
    </div>
  );
}

export function Legend({ parts }: { parts: Part[] }) {
  return (
    <ul className="legend">
      {parts.map((part) => (
        <li key={part.label}>
          <span aria-hidden="true" className={`swatch tone-${part.tone}`} />
          <span>{part.label}</span>
          {part.figure !== undefined && <strong>{part.figure}</strong>}
        </li>
      ))}
    </ul>
  );
}
