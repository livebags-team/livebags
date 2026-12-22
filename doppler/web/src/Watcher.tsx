import { useEffect } from 'react';
import { api } from '../../kit/src/api';
import { loadBags, saveBags } from '../../kit/src/store';
import { crossedStep, pnlPct, targetHit } from '../../core/bag';
import { pct } from '../../kit/src/format';
import { notify } from './alerts';

/** One poll loop for all open bags: buzzes and notifies on steps and targets. */
export function Watcher() {
  useEffect(() => {
    let alive = true;
    const run = async () => {
      if (document.hidden) return;
      const bags = loadBags().filter((b) => !b.closedAt);
      const keys = [...new Set(bags.map((b) => `${b.chain}:${b.token}`))];
      const prices = new Map<string, number>();
      await Promise.all(keys.map(async (k) => {
        const [chain, token] = k.split(':');
        try { const t = await api.token(chain, token); prices.set(k, t.priceUsd ?? t.priceNumeraire); } catch { /* keep last */ }
      }));
      if (!alive) return;
      let changed = false;
      const all = loadBags().map((b) => {
        const p = prices.get(`${b.chain}:${b.token}`);
        if (b.closedAt || p == null || !(p > 0)) return b;
        const pnl = pnlPct(b.entryPrice, p);
        const hit = targetHit(b, p);
        const step = crossedStep(b, pnl);
        if (hit && b.lastStep !== (hit === 'take-profit' ? 9999 : -9999)) {
          notify(hit === 'take-profit' ? `${b.symbol} hit your take-profit` : `${b.symbol} hit your stop-loss`, `${pct(pnl)} now. Open the bag to zip it.`, `/?bag=${b.id}`);
          changed = true;
          return { ...b, lastStep: hit === 'take-profit' ? 9999 : -9999 };
        }
        if (step != null && Math.abs(b.lastStep ?? 0) < 9999) {
          notify(`${b.symbol} ${pnl >= 0 ? 'is up' : 'is down'} ${pct(pnl)}`, 'Your bag just crossed another step.', `/?bag=${b.id}`);
          changed = true;
          return { ...b, lastStep: step };
        }
        return b;
      });
      if (changed) saveBags(all);
    };
    run();
    const id = setInterval(run, 15_000);
    return () => { alive = false; clearInterval(id); };
  }, []);
  return null;
}
