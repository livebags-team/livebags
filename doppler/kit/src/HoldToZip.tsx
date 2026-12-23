import { useEffect, useRef, useState } from 'react';

/** Press and hold to close a bag. Letting go early opens the bag back up. */
export function HoldToZip({ onZip, label = 'Hold to zip & sell', holdMs = 1200, disabled }: { onZip: () => void; label?: string; holdMs?: number; disabled?: boolean }) {
  const [p, setP] = useState(0);
  const raf = useRef(0);
  const start = useRef(0);
  const done = useRef(false);
  const stop = () => { cancelAnimationFrame(raf.current); if (!done.current) setP(0); };
  const begin = () => {
    if (disabled) return;
    done.current = false; start.current = performance.now();
    navigator.vibrate?.(15);
    const step = (t: number) => {
      const k = Math.min(1, (t - start.current) / holdMs);
      setP(k);
      if (k >= 1) { done.current = true; navigator.vibrate?.([30, 40, 60]); onZip(); return; }
      raf.current = requestAnimationFrame(step);
    };
    raf.current = requestAnimationFrame(step);
  };
  useEffect(() => () => cancelAnimationFrame(raf.current), []);
  return (
    <button
      className={`lb-hold ${p > 0 ? 'lb-holding' : ''}`} disabled={disabled}
      onPointerDown={begin} onPointerUp={stop} onPointerLeave={stop} onPointerCancel={stop}
      onKeyDown={(e) => { if ((e.key === ' ' || e.key === 'Enter') && !e.repeat) begin(); }} onKeyUp={stop}
      style={{ ['--p' as string]: p }}
      aria-label={label}
    >
      <span className="lb-hold-fill" />
      <span className="lb-hold-label">{p >= 1 ? 'Zipping…' : label}</span>
    </button>
  );
}
