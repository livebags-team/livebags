import { bagsyMood } from '../../core/bag.js';

/**
 * Bagsy, the LiveBags mascot (the purple bag from the LiveBags brand).
 * Swells with profit, sags on a loss, and zips shut as a bag closes (zip 0..1).
 */
export function Bagsy({ pnl = 0, zip = 0, size = 72 }: { pnl?: number; zip?: number; size?: number }) {
  const mood = bagsyMood(pnl);
  const sx = 1 + 0.12 * mood;
  const sy = 1 + 0.08 * mood;
  const z = Math.min(1, Math.max(0, zip));
  const l = 32.5, r = 75.5, y = 44.6;
  const zx = l + (r - l) * z;
  const up = pnl >= 0;
  const teeth: number[] = [];
  for (let tx = l + 1.5; tx < zx - 1; tx += 2.4) teeth.push(tx);
  const coins: Array<[number, number]> = z < 0.995 ? [[0.45, 0], [0.64, 1], [0.83, 0]] : [];
  return (
    <svg width={size} height={size * 76 / 72} viewBox="18 10 72 76" role="img" aria-label={up ? 'Bagsy is happy' : 'Bagsy is sagging'} style={{ overflow: 'visible' }}>
      <g style={{ transformOrigin: '54px 80px', transform: `scale(${sx}, ${sy})`, transition: 'transform .6s cubic-bezier(.2,.8,.2,1)' }}>
        <path d="M44 40V35a10 10 0 0 1 20 0v5" fill="none" stroke="#B98AFF" strokeWidth="5" strokeLinecap="round" />
        {coins.map(([f, k], i) => {
          const cx = l + (r - l) * f;
          if (cx < zx + 2.5) return null;
          const cy = y - 4.6 - k * 2.2 + z * 7;
          return (
            <g key={i}>
              <circle cx={cx} cy={cy + 0.8} r="5" fill="#B45309" />
              <circle cx={cx} cy={cy} r="4.8" fill="#FACC15" />
              <circle cx={cx - 1.5} cy={cy - 1.6} r="1.3" fill="#FFF6C7" />
            </g>
          );
        })}
        <path d="M34 40h40a4 4 0 0 1 4 4l2 30a6 6 0 0 1-6 6.5H34a6 6 0 0 1-6-6.5l2-30a4 4 0 0 1 4-4z" fill="#9945FF" />
        {z < 0.995 && <rect x={zx} y={y - 2.6} width={Math.max(0, r - zx)} height="5.2" rx="2.6" fill="#2A1450" />}
        {z > 0.01 && <rect x={l} y={y - 1.8} width={zx - l} height="3.6" rx="1.8" fill="#E9D5FF" />}
        {teeth.map((tx) => <line key={tx} x1={tx} y1={y - 1.8} x2={tx} y2={y + 1.8} stroke="#6D28D9" strokeWidth="0.9" />)}
        <rect x={zx - 3.2} y={y - 3.2} width="6.4" height="6.4" rx="1.3" fill="#D1D5DB" />
        <rect x={zx - 1.5} y={y + 2.8} width="3" height="6.2" rx="1.3" fill="#9CA3AF" />
        <circle cx="45" cy="54" r="4.2" fill="#fff" /><circle cx="46.2" cy="54.8" r="1.9" fill="#0B0F14" />
        <circle cx="63" cy="54" r="4.2" fill="#fff" /><circle cx="64.2" cy="54.8" r="1.9" fill="#0B0F14" />
        {up
          ? <path d="M41 70l6.5-4 6 3 11.5-7.5" fill="none" stroke="#22C55E" strokeWidth="3.6" strokeLinecap="round" strokeLinejoin="round" />
          : <path d="M41 66l6.5 4 6-3 11.5 7.5" fill="none" stroke="#EF4444" strokeWidth="3.6" strokeLinecap="round" strokeLinejoin="round" />}
      </g>
    </svg>
  );
}
