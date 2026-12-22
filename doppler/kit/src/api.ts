import type { LaunchState, Quote, TokenState, TxStep } from '../../core/types.js';

/** Where the LiveBags for Doppler API lives. Integrators can point this at their own deployment. */
let BASE = '';
export function setApiBase(url: string) { BASE = url.replace(/\/$/, ''); }
export function apiBase() { return BASE; }

async function get<T>(path: string): Promise<T> {
  const r = await fetch(`${BASE}${path}`);
  const j = await r.json();
  if (!r.ok) throw new Error(j?.error ?? `Request failed (${r.status})`);
  return j as T;
}

export const api = {
  token: (chain: string, address: string) => get<TokenState>(`/api/token?chain=${chain}&address=${address}`),
  quote: (chain: string, address: string, side: 'buy' | 'sell', amount: string, slippageBps = 300) =>
    get<Quote>(`/api/quote?chain=${chain}&address=${address}&side=${side}&amount=${amount}&slippageBps=${slippageBps}`),
  launch: (chain: string, address: string, minutes = 60) => get<LaunchState>(`/api/launch?chain=${chain}&address=${address}&minutes=${minutes}`),
  recent: (chain: string, limit = 12) => get<Array<{ address: string; name: string; symbol: string; decimals: number; image?: string; block: string }>>(`/api/recent?chain=${chain}&limit=${limit}`),
  balance: (chain: string, token: string, wallet: string) => get<{ balance: string }>(`/api/balance?chain=${chain}&token=${token}&wallet=${wallet}`),
  swap: async (body: { chain: string; address: string; side: 'buy' | 'sell'; amount: string; wallet: string; slippageBps?: number }) => {
    const r = await fetch(`${BASE}/api/swap`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(body) });
    const j = await r.json();
    if (!r.ok) throw new Error(j?.error ?? `Request failed (${r.status})`);
    return j as { quote: Quote; steps: TxStep[] };
  },
};
