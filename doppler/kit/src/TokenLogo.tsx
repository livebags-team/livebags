import { useState } from 'react';
import { apiBase } from './api.js';

/** Logo through LiveBags' own logo endpoint, so it loads in every browser. */
export function logoUrl(image?: string): string | undefined {
  if (!image) return undefined;
  return `${apiBase()}/api/logo?u=${encodeURIComponent(image)}`;
}

const TINTS = [['#B7E4A8', '#7CC98A'], ['#F5B3C8', '#E987A8'], ['#B9C7F7', '#8EA3EE'], ['#F7D7A8', '#EDB46E'], ['#C9B6F5', '#A98BEB'], ['#A8DEE8', '#73C3D3']];

/** A token's logo as a rounded square, Doppler style; falls back to its first letter. */
export function TokenLogo({ image, symbol, size = 22 }: { image?: string; symbol: string; size?: number }) {
  const [broken, setBroken] = useState(false);
  const src = logoUrl(image);
  const style = { width: size, height: size, borderRadius: Math.round(size * 0.28) };
  if (src && !broken) return <img className="lb-logo" src={src} alt="" style={style} loading="lazy" onError={() => setBroken(true)} />;
  const i = [...symbol].reduce((a, c) => a + c.charCodeAt(0), 0) % TINTS.length;
  const [a, b] = TINTS[i];
  return (
    <span className="lb-logo lb-logo-letter" aria-hidden style={{ ...style, background: `linear-gradient(135deg, ${a}, ${b})`, fontSize: Math.round(size * 0.45) }}>
      {(symbol[0] ?? '?').toUpperCase()}
    </span>
  );
}
