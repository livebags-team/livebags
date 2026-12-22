import { bagsyMood } from '../../core/bag.js';

/** Bagsy, the LiveBags mascot: swells with profit, sags on a loss, zips shut as a bag closes (zip 0..1). */
export function Bagsy({ pnl = 0, zip = 0, size = 72 }: { pnl?: number; zip?: number; size?: number }) {
  const mood = bagsyMood(pnl);
  const sx = 1 + 0.12 * mood;
  const sy = 1 + 0.08 * mood;
  const smile = 8 * mood; // rising-line smile
  const color = pnl >= 0 ? '#22C55E' : '#EF4444';
  const zipX = 24 + 52 * Math.min(1, Math.max(0, zip));
  return (
    <svg width={size} height={size} viewBox="0 0 100 100" role="img" aria-label={pnl >= 0 ? 'Bagsy is happy' : 'Bagsy is sagging'}>
      <g style={{ transformOrigin: '50px 92px', transform: `scale(${sx}, ${sy})`, transition: 'transform .6s cubic-bezier(.2,.8,.2,1)' }}>
        <path d="M22 34 Q50 26 78 34 L86 82 Q50 98 14 82 Z" fill="#FFC53D" stroke="#1A1206" strokeWidth="3" strokeLinejoin="round" />
        <path d="M24 34 L76 34" stroke="#1A1206" strokeWidth="3" strokeDasharray="4 3" />
        <rect x={zipX - 4} y="29" width="8" height="10" rx="2" fill="#1A1206" style={{ transition: 'x .35s ease' }} />
        {zip > 0 && <path d={`M24 34 L${zipX} 34`} stroke="#1A1206" strokeWidth="5" />}
        <circle cx="38" cy="56" r="4" fill="#1A1206" />
        <circle cx="62" cy="56" r="4" fill="#1A1206" />
        <path d={`M34 ${72 + smile * 0.3} Q50 ${72 + smile} 66 ${72 - smile * 0.6}`} fill="none" stroke={color} strokeWidth="4" strokeLinecap="round" />
      </g>
    </svg>
  );
}
