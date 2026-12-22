import { pnlPct, targetBarPosition, toUnits, type Bag } from '../../core/bag.js';
import type { TokenState } from '../../core/types.js';
import { Bagsy } from './Bagsy.js';
import { pct, price, usd } from './format.js';
import { useRolling } from './hooks.js';

/** The live bag card: the same card LiveBags shows on a lock screen, for any screen. */
export function LiveBagCard({ bag, token, onOpen, compact }: { bag: Bag; token: TokenState | null; onOpen?: () => void; compact?: boolean }) {
  const now = token?.priceUsd ?? token?.priceNumeraire ?? bag.entryPrice;
  const pnl = bag.closedAt ? pnlPct(bag.entryPrice, bag.closePrice ?? bag.entryPrice) : pnlPct(bag.entryPrice, now);
  const rolled = useRolling(pnl);
  const value = toUnits(bag.amount, bag.decimals) * (bag.closedAt ? bag.closePrice ?? 0 : now);
  const pos = targetBarPosition(bag, now);
  const up = rolled >= 0;
  return (
    <div className={`lb-card ${compact ? 'lb-compact' : ''}`} onClick={onOpen} role={onOpen ? 'button' : undefined} tabIndex={onOpen ? 0 : undefined}>
      <Bagsy pnl={rolled} size={compact ? 48 : 64} zip={bag.closedAt ? 1 : 0} />
      <div className="lb-main">
        <div className="lb-row">
          {token?.token.image && <img className="lb-logo" src={token.token.image} alt="" />}
          <strong>{bag.symbol}</strong>
          <span className="lb-chip">{bag.mode === 'paper' ? 'Paper' : 'Wallet'}</span>
          {bag.closedAt && <span className="lb-chip lb-gold">Closed</span>}
        </div>
        <div className="lb-row lb-big">
          <span className={up ? 'lb-up' : 'lb-down'}>{pct(rolled)}</span>
          <span className="lb-muted">{usd(value)}</span>
        </div>
        {!compact && (
          <div className="lb-bar" aria-label="Stop-loss, entry and take-profit">
            <span className="lb-bar-entry" />
            <span className="lb-bar-dot" style={{ left: `${pos * 100}%` }} />
          </div>
        )}
        <div className="lb-row lb-small lb-muted">
          <span>Now {price(now)}</span><span>Entry {price(bag.entryPrice)}</span>
        </div>
      </div>
      <div className="lb-credit">Price from Doppler pool</div>
    </div>
  );
}
