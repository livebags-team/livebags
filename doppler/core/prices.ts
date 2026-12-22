// Dollar value of a pool's numeraire (usually ETH or WETH). Token prices themselves always come from the
// Doppler pool; only this conversion uses CoinGecko, through the key LiveBags already holds on Vercel.
import type { ChainConfig } from './chains.js';

const cache = new Map<string, { usd: number; at: number }>();
const TTL = 60_000;

export async function numeraireUsd(chain: ChainConfig, address: `0x${string}`): Promise<number | null> {
  const k = `${chain.geckoNetwork}:${address.toLowerCase()}`;
  const hit = cache.get(k);
  if (hit && Date.now() - hit.at < TTL) return hit.usd;
  const key = (process.env.COINGECKO_API_KEY ?? '').trim();
  const pro = process.env.COINGECKO_PLAN !== 'demo';
  // With the LiveBags CoinGecko key: CoinGecko's on-chain API. Without one: GeckoTerminal's keyless public API.
  const url = key
    ? `${pro ? 'https://pro-api.coingecko.com/api/v3' : 'https://api.coingecko.com/api/v3'}/onchain/simple/networks/${chain.geckoNetwork}/token_price/${address.toLowerCase()}`
    : `https://api.geckoterminal.com/api/v2/simple/networks/${chain.geckoNetwork}/token_price/${address.toLowerCase()}`;
  const headers: Record<string, string> = { accept: 'application/json' };
  if (key) headers[pro ? 'x-cg-pro-api-key' : 'x-cg-demo-api-key'] = key;
  try {
    const r = await fetch(url, { headers, signal: AbortSignal.timeout(5000) });
    if (!r.ok) return hit?.usd ?? null;
    const j = (await r.json()) as { data?: { attributes?: { token_prices?: Record<string, string> } } };
    const v = Number(j.data?.attributes?.token_prices?.[address.toLowerCase()]);
    if (!Number.isFinite(v) || v <= 0) return hit?.usd ?? null;
    cache.set(k, { usd: v, at: Date.now() });
    return v;
  } catch {
    return hit?.usd ?? null;
  }
}
