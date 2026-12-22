// Pure bag math. No network, no chain code: shared by the web app, the kit and tests.

export interface Bag {
  id: string;
  chain: string;
  token: `0x${string}`;
  symbol: string;
  /** 'wallet' = real tokens in a connected wallet; 'paper' = practice, no funds. */
  mode: 'wallet' | 'paper';
  /** Amount of tokens in the bag, base units as a decimal string. */
  amount: string;
  decimals: number;
  /** Entry price in USD per whole token (or numeraire if USD unknown). */
  entryPrice: number;
  /** Optional targets, as prices. */
  takeProfit?: number;
  stopLoss?: number;
  /** Buzz every time PnL crosses another step of this many percent. */
  stepPct: number;
  openedAt: number;
  closedAt?: number;
  closePrice?: number;
  /** Last step the user was alerted at (signed integer number of steps). */
  lastStep?: number;
}

export function pnlPct(entry: number, now: number): number {
  if (!(entry > 0) || !Number.isFinite(now)) return 0;
  return ((now - entry) / entry) * 100;
}

export function bagValue(amount: string, decimals: number, price: number): number {
  return toUnits(amount, decimals) * price;
}

export function toUnits(amount: string, decimals: number): number {
  if (!amount) return 0;
  const neg = amount.startsWith('-');
  const s = (neg ? amount.slice(1) : amount).padStart(decimals + 1, '0');
  const whole = s.slice(0, s.length - decimals) || '0';
  const frac = decimals ? s.slice(s.length - decimals) : '';
  const v = Number(`${whole}.${frac || '0'}`);
  return neg ? -v : v;
}

export function fromUnits(value: number, decimals: number): string {
  if (!(value > 0)) return '0';
  const [w, f = ''] = value.toFixed(Math.min(decimals, 18)).split('.');
  return (BigInt(w) * 10n ** BigInt(decimals) + BigInt((f + '0'.repeat(decimals)).slice(0, decimals) || '0')).toString();
}

/** Integer step index for a PnL: +23% with 10% steps -> 2, -12% -> -1. */
export function stepIndex(pnl: number, stepPct: number): number {
  if (!(stepPct > 0)) return 0;
  return pnl >= 0 ? Math.floor(pnl / stepPct) : -Math.floor(-pnl / stepPct);
}

/** Returns the new step if the bag crossed into a step it hasn't buzzed for yet, otherwise null. */
export function crossedStep(bag: Bag, pnl: number): number | null {
  const s = stepIndex(pnl, bag.stepPct);
  const last = bag.lastStep ?? 0;
  return s !== last ? s : null;
}

/**
 * Position of the live price on the stop-loss -> entry -> take-profit bar, 0..1.
 * Entry sits at 0.5 when both targets are set.
 */
export function targetBarPosition(bag: Pick<Bag, 'entryPrice' | 'takeProfit' | 'stopLoss'>, price: number): number {
  const { entryPrice: e, takeProfit: tp, stopLoss: sl } = bag;
  const lo = sl ?? e * 0.5;
  const hi = tp ?? e * 2;
  if (price <= e) return clamp(0.5 * (price - lo) / Math.max(e - lo, 1e-30), 0, 0.5);
  return clamp(0.5 + 0.5 * (price - e) / Math.max(hi - e, 1e-30), 0.5, 1);
}

export type TargetHit = 'take-profit' | 'stop-loss' | null;
export function targetHit(bag: Pick<Bag, 'takeProfit' | 'stopLoss'>, price: number): TargetHit {
  if (bag.takeProfit && price >= bag.takeProfit) return 'take-profit';
  if (bag.stopLoss && price <= bag.stopLoss) return 'stop-loss';
  return null;
}

/** Words for the closed-bag card, kept from the original LiveBags. */
export function closeWords(symbol: string, pnl: number): { title: string; line: string } {
  if (pnl >= 0) return { title: 'Bag secured', line: `${symbol} bag closed. Profit bagged.` };
  return { title: 'Bag closed', line: `${symbol} bag closed. Lesson bagged, on to the next.` };
}

/** Bagsy's mood drives how much he swells (+) or sags (-): -1..1. */
export function bagsyMood(pnl: number): number {
  return clamp(Math.tanh(pnl / 50), -1, 1);
}

export function clamp(v: number, lo: number, hi: number): number {
  return Math.min(hi, Math.max(lo, v));
}

export function applySlippage(amountOut: bigint, slippageBps: number): bigint {
  const bps = BigInt(Math.max(0, Math.min(5000, Math.round(slippageBps))));
  return (amountOut * (10_000n - bps)) / 10_000n;
}
