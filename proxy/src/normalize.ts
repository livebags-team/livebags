// Pure functions that turn CoinGecko responses into the small, stable shapes the app reads.
// Every number CoinGecko returns as a string is parsed here; anything missing becomes null.

export type Json = any;

export const ATTRIBUTION = "Data by CoinGecko API";
export const NETWORK = "solana";

export function num(v: unknown): number | null {
  if (v === null || v === undefined || v === "") return null;
  const n = typeof v === "number" ? v : Number(v);
  return Number.isFinite(n) ? n : null;
}

/** "solana_ABC" -> "ABC" */
export function stripNetwork(id: unknown): string | null {
  if (typeof id !== "string") return null;
  const i = id.indexOf("_");
  return i >= 0 ? id.slice(i + 1) : id;
}

function pick(obj: Json, key: string): Json {
  if (!obj || typeof obj !== "object") return undefined;
  if (key in obj) return obj[key];
  // Solana addresses are case-sensitive, but be tolerant if upstream changes key casing.
  const lower = key.toLowerCase();
  for (const k of Object.keys(obj)) if (k.toLowerCase() === lower) return obj[k];
  return undefined;
}

export interface PriceQuote {
  priceUsd: number | null;
  change24hPct: number | null;
  liquidityUsd: number | null;
  lastTradeAt: number | null;
}

/** /onchain/simple/networks/solana/token_price/{addresses} */
export function normalizePrices(raw: Json, addresses: string[]): Record<string, PriceQuote> {
  const a = raw?.data?.attributes ?? {};
  const out: Record<string, PriceQuote> = {};
  for (const addr of addresses) {
    const ts = num(pick(a.last_trade_timestamp, addr));
    out[addr] = {
      priceUsd: num(pick(a.token_prices, addr)),
      change24hPct: num(pick(a.h24_price_change_percentage, addr)),
      liquidityUsd: num(pick(a.total_reserve_in_usd, addr)),
      lastTradeAt: ts,
    };
  }
  return out;
}

export interface PoolSummary {
  address: string;
  name: string | null;
  dex: string | null;
  liquidityUsd: number | null;
  volume24hUsd: number | null;
  createdAt: string | null;
}

function poolFrom(p: Json): PoolSummary | null {
  const at = p?.attributes;
  const address = at?.address ?? stripNetwork(p?.id);
  if (!address) return null;
  return {
    address,
    name: at?.name ?? null,
    dex: stripNetwork(p?.relationships?.dex?.data?.id) ?? p?.relationships?.dex?.data?.id ?? null,
    liquidityUsd: num(at?.reserve_in_usd),
    volume24hUsd: num(at?.volume_usd?.h24),
    createdAt: at?.pool_created_at ?? null,
  };
}

export interface TokenDetail {
  address: string;
  name: string | null;
  symbol: string | null;
  imageUrl: string | null;
  decimals: number | null;
  priceUsd: number | null;
  fdvUsd: number | null;
  marketCapUsd: number | null;
  volume24hUsd: number | null;
  liquidityUsd: number | null;
  topPool: PoolSummary | null;
  safety: {
    gtScore: number | null;
    mintAuthority: string | null;
    freezeAuthority: string | null;
    holders: number | null;
    top10Pct: number | null;
  };
}

/** /onchain/networks/solana/tokens/{address}?include=top_pools  +  /tokens/{address}/info */
export function normalizeToken(address: string, tokenRaw: Json, infoRaw: Json | null): TokenDetail {
  const t = tokenRaw?.data?.attributes ?? {};
  const info = infoRaw?.data?.attributes ?? {};
  const pools: PoolSummary[] = (tokenRaw?.included ?? [])
    .filter((x: Json) => x?.type === "pool")
    .map(poolFrom)
    .filter((x: PoolSummary | null): x is PoolSummary => x !== null);
  pools.sort((a, b) => (b.liquidityUsd ?? 0) - (a.liquidityUsd ?? 0));
  const dist = info?.holders?.distribution_percentage ?? {};
  const imageUrl = t.image_url && t.image_url !== "missing.png" ? t.image_url : info.image_url ?? null;
  return {
    address,
    name: t.name ?? info.name ?? null,
    symbol: t.symbol ?? info.symbol ?? null,
    imageUrl: imageUrl && imageUrl !== "missing.png" ? imageUrl : null,
    decimals: num(t.decimals),
    priceUsd: num(t.price_usd),
    fdvUsd: num(t.fdv_usd),
    marketCapUsd: num(t.market_cap_usd),
    volume24hUsd: num(t.volume_usd?.h24),
    liquidityUsd: num(t.total_reserve_in_usd),
    topPool: pools[0] ?? null,
    safety: {
      gtScore: num(info.gt_score),
      mintAuthority: info.mint_authority ?? null,
      freezeAuthority: info.freeze_authority ?? null,
      holders: num(info?.holders?.count),
      top10Pct: num(dist.top_10),
    },
  };
}

export interface Candle { t: number; o: number; h: number; l: number; c: number; v: number }

/** /onchain/networks/solana/pools/{pool}/ohlcv/{timeframe} — returned oldest first. */
export function normalizeOhlcv(raw: Json): Candle[] {
  const list: Json[] = raw?.data?.attributes?.ohlcv_list ?? [];
  const candles: Candle[] = [];
  for (const row of list) {
    if (!Array.isArray(row) || row.length < 6) continue;
    const [t, o, h, l, c, v] = row.map(num);
    if (t === null || o === null || h === null || l === null || c === null) continue;
    candles.push({ t, o, h, l, c, v: v ?? 0 });
  }
  candles.sort((a, b) => a.t - b.t);
  return candles;
}

export interface SearchHit {
  address: string;
  name: string | null;
  symbol: string | null;
  imageUrl: string | null;
  priceUsd: number | null;
  liquidityUsd: number | null;
  change24hPct: number | null;
  poolAddress: string;
  poolName: string | null;
}

const QUOTE_ADDRESSES = new Set([
  "So11111111111111111111111111111111111111112", // wSOL
  "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v", // USDC
  "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB", // USDT
]);

/** /onchain/search/pools?network=solana&include=base_token,quote_token — one hit per token, deepest pool wins. */
export function normalizeSearch(raw: Json): SearchHit[] {
  const tokens = new Map<string, Json>();
  for (const inc of raw?.included ?? []) {
    if (inc?.type === "token") tokens.set(inc.id, inc.attributes ?? {});
  }
  const best = new Map<string, SearchHit>();
  for (const p of raw?.data ?? []) {
    const at = p?.attributes ?? {};
    const baseId = p?.relationships?.base_token?.data?.id;
    const quoteId = p?.relationships?.quote_token?.data?.id;
    let tokenId = baseId;
    let priceUsd = num(at.base_token_price_usd);
    // If the "base" side is SOL/USDC and the quote is the real token, look at the quote side.
    const baseAddr = stripNetwork(baseId);
    if (baseAddr && QUOTE_ADDRESSES.has(baseAddr) && quoteId) {
      tokenId = quoteId;
      priceUsd = num(at.quote_token_price_usd);
    }
    const address = stripNetwork(tokenId);
    const poolAddress = at.address ?? stripNetwork(p?.id);
    if (!address || !poolAddress) continue;
    const tok = tokens.get(tokenId) ?? {};
    const hit: SearchHit = {
      address,
      name: tok.name ?? null,
      symbol: tok.symbol ?? null,
      imageUrl: tok.image_url && tok.image_url !== "missing.png" ? tok.image_url : null,
      priceUsd,
      liquidityUsd: num(at.reserve_in_usd),
      change24hPct: num(at.price_change_percentage?.h24),
      poolAddress,
      poolName: at.name ?? null,
    };
    const prev = best.get(address);
    if (!prev || (hit.liquidityUsd ?? 0) > (prev.liquidityUsd ?? 0)) best.set(address, hit);
  }
  return [...best.values()].sort((a, b) => (b.liquidityUsd ?? 0) - (a.liquidityUsd ?? 0));
}

export interface Holding {
  address: string;
  name: string | null;
  symbol: string | null;
  tokenType: string | null;
  balance: number | null;
  priceUsd: number | null;
  valueUsd: number | null;
  change24hPct: number | null;
  liquidityUsd: number | null;
}

/** /onchain/wallets/{address}/balances?networks=solana */
export function normalizeHoldings(raw: Json): { totalValueUsd: number | null; holdings: Holding[] } {
  const at = raw?.data?.attributes ?? {};
  const holdings: Holding[] = (at.balances ?? []).map((b: Json) => ({
    address: b.address,
    name: b.name ?? null,
    symbol: b.symbol ?? null,
    tokenType: b.token_type ?? null,
    balance: num(b.balance),
    priceUsd: num(b.price_usd),
    valueUsd: num(b.value_usd),
    change24hPct: num(b.h24_price_change_percentage),
    liquidityUsd: num(b.total_reserve_in_usd),
  })).filter((h: Holding) => typeof h.address === "string");
  return { totalValueUsd: num(at.total_value_usd), holdings };
}

export interface TokenPnl {
  address: string;
  symbol: string | null;
  averageBuyPriceUsd: number | null;
  realizedPnlUsd: number | null;
  unrealizedPnlUsd: number | null;
  buyCount: number | null;
}

/** /onchain/wallets/{address}/pnl?networks=solana */
export function normalizePnl(raw: Json): TokenPnl[] {
  const stats: Json[] = raw?.data?.attributes?.token_stats ?? [];
  return stats
    .filter((s) => typeof s?.address === "string")
    .map((s) => {
      const avg = num(s.average_buy_price_usd);
      return {
        address: s.address,
        symbol: s.symbol ?? null,
        // CoinGecko reports "0.0" when there were no buys; treat that as unknown.
        averageBuyPriceUsd: avg !== null && avg > 0 ? avg : null,
        realizedPnlUsd: num(s.realized_pnl_usd),
        unrealizedPnlUsd: num(s.unrealized_pnl_usd),
        buyCount: num(s.total_buy_count),
      };
    });
}

export interface SwapQuote {
  inputMint: string;
  outputMint: string;
  inAmount: string;
  outAmount: string;
  minOutAmount: string | null;
  priceImpactPct: number | null;
  slippageBps: number | null;
  route: string[];
}

/** Jupiter /swap/v1/quote -> the few fields the review sheet shows. The raw quote is passed back untouched for /swap. */
export function normalizeQuote(raw: Json): SwapQuote {
  const labels: string[] = (raw?.routePlan ?? [])
    .map((r: Json) => r?.swapInfo?.label)
    .filter((l: unknown): l is string => typeof l === "string");
  return {
    inputMint: raw?.inputMint,
    outputMint: raw?.outputMint,
    inAmount: String(raw?.inAmount ?? "0"),
    outAmount: String(raw?.outAmount ?? "0"),
    minOutAmount: raw?.otherAmountThreshold != null ? String(raw.otherAmountThreshold) : null,
    priceImpactPct: num(raw?.priceImpactPct) !== null ? (num(raw?.priceImpactPct) as number) * 100 : null,
    slippageBps: num(raw?.slippageBps),
    route: [...new Set(labels)],
  };
}
