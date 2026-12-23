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
const SUB = '₀₁₂₃₄₅₆₇₈₉';
/** Prices the way Doppler shows them: $0.0₄1012 for 0.00001012. */
export function price(v: number | null | undefined): string {
  if (v == null || !Number.isFinite(v) || v === 0) return '—';
  if (v >= 1) return `$${v.toFixed(4)}`;
  let zeros = -Math.floor(Math.log10(v)) - 1; // 0.00001012 has 4 zeros after the point
  let d = Math.round(v * 10 ** (zeros + 4));
  if (d >= 10000) { zeros -= 1; d = Math.round(v * 10 ** (zeros + 4)); }
  if (zeros >= 3 && zeros < 40) {
    const digits = String(d).slice(0, 4);
    return `$0.0${String(zeros).split('').map((d) => SUB[Number(d)]).join('')}${digits}`;
  }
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
