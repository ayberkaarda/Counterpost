import type { CSSProperties } from 'react';
import type { Payment } from '../api/queries';
import { formatMinor } from '../money/money';
import { Fits } from '../ui/Tiles';
import './BalanceBlock.css';

interface Balance {
  currency: string;
  posted: number;
  held: number;
  available: number;
}

interface Props {
  /** Null while it is loading. The block has its final size already. */
  balance: Balance | null;
  /** All open holds. Null if only their sum is known: for a time in the past, or when there are too many to list. */
  holds: Payment[] | null;
  /** A system account mirrors the outside world. Nothing on it can be held. */
  system: boolean;
}

/** With more tiles than this, none of them is wide enough to be read. */
const MOST_TILES = 12;

/** The posted balance as an area, split into what is available and what is on hold. */
export function BalanceBlock({ balance, holds, system }: Props) {
  if (!balance) return <div className="balance" role="status" aria-label="Loading the balance" />;

  const { currency, posted, held } = balance;
  const share = posted > 0 ? Math.min(held / posted, 1) : 0;
  const available = formatMinor(balance.available, currency);
  const whole = formatMinor(posted, currency);
  const tiles = holds && holds.length > 0 && holds.length <= MOST_TILES ? holds : null;

  return (
    <section
      className="balance"
      aria-label={system ? 'Posted balance' : 'Posted balance, split by area into available and on hold'}
    >
      <div className="balance-available" style={{ flexGrow: 1 - share }}>
        <div className="balance-head">
          <h2>{system ? 'Posted' : 'Available'}</h2>
          {!system && (
            <p>
              Posted, <span className="nowrap">the whole block</span>
              <strong style={fitted(whole, 8, 60)}>{whole}</strong>
            </p>
          )}
        </div>
        <p className="balance-figure" style={fitted(available, 7.6, 108)}>
          {available}
        </p>
      </div>
      {held > 0 && (
        <div className="balance-held" role="list" aria-label="On hold" style={{ flexGrow: share }}>
          {tiles ? (
            tiles.map((payment) => (
              <Tile
                key={payment.id}
                share={payment.amount}
                figure={formatMinor(payment.amount, currency)}
                name={payment.id}
              />
            ))
          ) : (
            <Tile share={1} figure={formatMinor(held, currency)} name="on hold" />
          )}
        </div>
      )}
    </section>
  );
}

function Tile({ share, figure, name }: { share: number; figure: string; name: string }) {
  return (
    <div className="balance-tile tone-held" role="listitem" style={{ flexGrow: share }}>
      <Fits strong>{figure}</Fits>
      <Fits>{name}</Fits>
    </div>
  );
}

/** The largest size at which a figure of this length fits in `width` percent of the block. */
function fitted(figure: string, shortest: number, width: number): CSSProperties {
  const size = width / (Math.max(shortest, figure.length) * 0.56);
  return { '--fitted': `${size.toFixed(2)}cqi` } as CSSProperties;
}
