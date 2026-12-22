import type { VercelRequest, VercelResponse } from '@vercel/node';

export const isAddress = (v: unknown): v is `0x${string}` => typeof v === 'string' && /^0x[0-9a-fA-F]{40}$/.test(v);

/** Open CORS: the drop-in kit runs inside other Doppler apps' pages. */
export function cors(req: VercelRequest, res: VercelResponse): boolean {
  res.setHeader('access-control-allow-origin', '*');
  res.setHeader('access-control-allow-methods', 'GET,POST,OPTIONS');
  res.setHeader('access-control-allow-headers', 'content-type');
  if (req.method === 'OPTIONS') { res.status(204).end(); return true; }
  return false;
}

export function q(req: VercelRequest, name: string): string | undefined {
  const v = req.query[name];
  return Array.isArray(v) ? v[0] : v;
}

export async function run(res: VercelResponse, fn: () => Promise<unknown>, cacheSeconds = 0) {
  try {
    const body = await fn();
    if (cacheSeconds) res.setHeader('cache-control', `s-maxage=${cacheSeconds}, stale-while-revalidate=${cacheSeconds * 2}`);
    res.status(200).json(body);
  } catch (e) {
    const msg = e instanceof Error ? e.message.split('\n')[0] : String(e);
    res.status(400).json({ error: msg });
  }
}

export function bigintParam(v: string | undefined, name: string): bigint {
  if (!v || !/^\d+$/.test(v)) throw new Error(`${name} must be a whole number in base units`);
  return BigInt(v);
}

export function slippage(v: string | undefined): number {
  const n = Number(v ?? 300);
  if (!Number.isFinite(n) || n < 0 || n > 5000) throw new Error('slippageBps must be between 0 and 5000');
  return n;
}
