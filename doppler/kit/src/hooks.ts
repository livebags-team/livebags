import { useEffect, useRef, useState } from 'react';
import { api } from './api.js';
import { loadBags } from './store.js';
import type { Bag } from '../../core/bag.js';
import type { LaunchState, TokenState } from '../../core/types.js';

/** Polls the token's Doppler pool. Pauses while the tab is hidden to save battery and RPC calls. */
export function useDopplerToken(chain: string | undefined, address: string | undefined, everyMs = 15_000) {
  const [data, setData] = useState<TokenState | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    if (!chain || !address) return;
    let alive = true;
    const tick = async () => {
      if (document.hidden) return;
      try { const t = await api.token(chain, address); if (alive) { setData(t); setError(null); } }
      catch (e) { if (alive) setError((e as Error).message); }
    };
    tick();
    const id = setInterval(tick, everyMs);
    const vis = () => !document.hidden && tick();
    document.addEventListener('visibilitychange', vis);
    return () => { alive = false; clearInterval(id); document.removeEventListener('visibilitychange', vis); };
  }, [chain, address, everyMs]);
  return { data, error };
}

export function useLaunch(chain: string | undefined, address: string | undefined, minutes = 60, everyMs = 20_000) {
  const [data, setData] = useState<LaunchState | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    if (!chain || !address) return;
    let alive = true;
    const tick = async () => {
      try { const t = await api.launch(chain, address, minutes); if (alive) { setData(t); setError(null); } }
      catch (e) { if (alive) setError((e as Error).message); }
    };
    tick();
    const id = setInterval(tick, everyMs);
    return () => { alive = false; clearInterval(id); };
  }, [chain, address, minutes, everyMs]);
  return { data, error };
}

export function useBags(): Bag[] {
  const [bags, setBags] = useState<Bag[]>(() => loadBags());
  useEffect(() => {
    const on = () => setBags(loadBags());
    window.addEventListener('livebags:bags', on);
    window.addEventListener('storage', on);
    return () => { window.removeEventListener('livebags:bags', on); window.removeEventListener('storage', on); };
  }, []);
  return bags;
}

/** Smoothly rolls a number toward its target, like the original app's rolling PnL. */
export function useRolling(target: number, ms = 600) {
  const [v, setV] = useState(target);
  const from = useRef(target);
  useEffect(() => {
    if (matchMedia('(prefers-reduced-motion: reduce)').matches) { setV(target); return; }
    const start = performance.now(); const a = from.current;
    let raf = 0;
    const step = (t: number) => {
      const k = Math.min(1, (t - start) / ms);
      const val = a + (target - a) * (1 - Math.pow(1 - k, 3));
      setV(val); from.current = val;
      if (k < 1) raf = requestAnimationFrame(step);
    };
    raf = requestAnimationFrame(step);
    return () => cancelAnimationFrame(raf);
  }, [target, ms]);
  return v;
}
