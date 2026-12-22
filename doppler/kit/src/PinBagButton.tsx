import { useState } from 'react';
import { api } from './api.js';
import { newBagId, upsertBag } from './store.js';
import type { Bag } from '../../core/bag.js';

/**
 * Drop-in "Pin as a LiveBag" button for any Doppler app's token or portfolio page.
 * Pins a paper bag at the current Doppler pool price, or a wallet bag for the amount the wallet holds.
 */
export function PinBagButton({ chain, address, wallet, appUrl, onPinned }: { chain: string; address: string; wallet?: string; appUrl?: string; onPinned?: (b: Bag) => void }) {
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState<string | null>(null);
  const pin = async () => {
    setBusy(true); setMsg(null);
    try {
      const t = await api.token(chain, address);
      const price = t.priceUsd ?? t.priceNumeraire;
      let amount = (10n ** BigInt(t.token.decimals) * 100n).toString(); // 100 tokens for a paper bag
      let mode: Bag['mode'] = 'paper';
      if (wallet) {
        const { balance } = await api.balance(chain, address, wallet);
        if (BigInt(balance) > 0n) { amount = balance; mode = 'wallet'; }
      }
      const bag: Bag = { id: newBagId(), chain, token: address as `0x${string}`, symbol: t.token.symbol, mode, amount, decimals: t.token.decimals, entryPrice: price, stepPct: 10, openedAt: Date.now() };
      if (appUrl) {
        const u = new URL('/', appUrl);
        u.searchParams.set('pin', JSON.stringify({ chain, token: address, mode, amount, entryPrice: price }));
        window.open(u.toString(), '_blank', 'noopener');
      } else upsertBag(bag);
      onPinned?.(bag);
      setMsg(mode === 'wallet' ? 'Pinned your bag' : 'Pinned a paper bag');
    } catch (e) { setMsg((e as Error).message); }
    finally { setBusy(false); }
  };
  return (
    <span className="lb-pin-wrap">
      <button className="lb-pin" onClick={pin} disabled={busy}>{busy ? 'Pinning…' : 'Pin as a LiveBag'}</button>
      {msg && <span className="lb-small lb-muted">{msg}</span>}
    </span>
  );
}
