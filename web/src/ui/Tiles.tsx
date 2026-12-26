import type { Part } from './Split';
import './Tiles.css';

/** A bar with words in it. It needs a {@link Legend} too, for screen readers and for parts that are too narrow. */
export function Tiles({ parts }: { parts: Part[] }) {
  return (
    <div className="tiles" aria-hidden="true">
      {parts.map(({ share, tone, label, short = label, figure }, index) => (
        <div
          key={label}
          className={`tile tone-${tone} ${index === 0 ? 'tile-large' : ''}`}
          style={{ flexGrow: share }}
        >
          {tone !== 'empty' && (
            <div>
              <Fits>{short}</Fits>
              {figure !== undefined && <Fits strong>{figure}</Fits>}
            </div>
          )}
        </div>
      ))}
    </div>
  );
}

/** Shows its text completely or not at all, because half an amount is a wrong amount. */
export function Fits({ children, strong = false }: { children: string; strong?: boolean }) {
  const Tag = strong ? 'strong' : 'span';
  return (
    <Tag className="fits">
      <span>{children}</span>
    </Tag>
  );
}
