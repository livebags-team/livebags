export function usd(v: number | null | undefined): string {
  if (v == null || !Number.isFinite(v)) return '—';
  const a = Math.abs(v);
  if (a >= 1e9) return `$${(v / 1e9).toFixed(2)}B`;
  if (a >= 1e6) return `$${(v / 1e6).toFixed(2)}M`;
  if (a >= 1e3) return `$${(v / 1e3).toFixed(1)}K`;
  if (a >= 1) return `$${v.toFixed(2)}`;
  if (a === 0) return '$0';
  return `$${v.toPrecision(3)}`;
}
export function price(v: number | null | undefined): string {
  if (v == null || !Number.isFinite(v) || v === 0) return '—';
  if (v >= 1) return `$${v.toFixed(4)}`;
  return `$${v.toPrecision(4)}`;
}
export function pct(v: number): string {
  const s = v >= 0 ? '+' : '';
  return `${s}${v.toFixed(Math.abs(v) < 10 ? 2 : 1)}%`;
}
export function num(v: number, digits = 4): string {
  if (!Number.isFinite(v)) return '—';
  if (v >= 1e6) return `${(v / 1e6).toFixed(2)}M`;
  if (v >= 1e3) return `${(v / 1e3).toFixed(2)}K`;
  return v.toPrecision(digits);
}
export const short = (a: string) => `${a.slice(0, 6)}…${a.slice(-4)}`;
