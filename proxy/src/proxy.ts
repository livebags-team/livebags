import { decodeSgtMint, findSeekerGenesisToken, TOKEN_2022_PROGRAM_ADDRESS } from "./seeker.js";
import { txDelta } from "./delta.js";
import { Hono } from "hono";
import type { Context } from "hono";
import {
  ATTRIBUTION,
  NETWORK,
  normalizeHoldings,
  normalizeQuote,
  normalizeOhlcv,
  normalizePnl,
  normalizePrices,
  normalizeSearch,
  normalizeToken,
} from "./normalize.js";

export interface ProxyConfig {
  apiKey: string;
  plan: "pro" | "demo";
  /** Optional Jupiter key (api.jup.ag); without it the keyless lite API is used. */
  jupiterApiKey?: string;
  /** Solana RPC used only to check transaction status. */
  rpcUrl?: string;
  fetchImpl?: typeof fetch;
  /** Read-only GitHub token so the app can find and download builds while the repo is private. */
  githubToken?: string;
  /** owner/repo that publishes the "dev-latest" release. */
  githubRepo?: string;
  /** Requests per minute per client IP. */
  rateLimitPerMinute?: number;
}

export class UpstreamError extends Error {
  constructor(public status: number, message: string) {
    super(message);
  }
}

const BASE58 = /^[1-9A-HJ-NP-Za-km-z]{32,44}$/;
const isAddress = (s: string) => BASE58.test(s);

/** Tiny TTL cache so many phones polling the same token cost one upstream call. */
class TtlCache {
  private store = new Map<string, { at: number; value: unknown }>();
  constructor(private maxEntries = 2000) {}
  get<T>(key: string, ttlMs: number): T | undefined {
    const hit = this.store.get(key);
    if (!hit) return undefined;
    if (Date.now() - hit.at > ttlMs) {
      this.store.delete(key);
      return undefined;
    }
    return hit.value as T;
  }
  set(key: string, value: unknown) {
    if (this.store.size >= this.maxEntries) {
      const oldest = this.store.keys().next().value;
      if (oldest !== undefined) this.store.delete(oldest);
    }
    this.store.set(key, { at: Date.now(), value });
  }
}

export function createApp(config: ProxyConfig) {
  const app = new Hono();
  const cache = new TtlCache();
  const doFetch = config.fetchImpl ?? fetch;
  const base = config.plan === "demo" ? "https://api.coingecko.com/api/v3" : "https://pro-api.coingecko.com/api/v3";
  const keyHeader = config.plan === "demo" ? "x-cg-demo-api-key" : "x-cg-pro-api-key";
  const limit = config.rateLimitPerMinute ?? 120;
  const hits = new Map<string, { windowStart: number; count: number }>();

  async function upstream(path: string, ttlMs: number): Promise<any> {
    const cached = cache.get<any>(path, ttlMs);
    if (cached !== undefined) return cached;
    if (!config.apiKey) throw new UpstreamError(503, "Proxy has no CoinGecko API key configured");
    const res = await doFetch(base + path, {
      headers: { accept: "application/json", [keyHeader]: config.apiKey },
    });
    if (!res.ok) {
      // Never echo upstream bodies or URLs: they can carry the key or plan details.
      const status = res.status === 401 || res.status === 403 ? 402 : res.status === 429 ? 429 : 502;
      const reason =
        status === 402 ? "This CoinGecko plan does not allow this endpoint"
        : status === 429 ? "CoinGecko rate limit reached, try again shortly"
        : `CoinGecko returned ${res.status}`;
      throw new UpstreamError(status, reason);
    }
    const json = await res.json();
    cache.set(path, json);
    return json;
  }

  const ok = (c: Context, body: Record<string, unknown>) =>
    c.json({ ...body, attribution: ATTRIBUTION, asOf: new Date().toISOString() });

  app.use("*", async (c, next) => {
    if (c.req.path === "/health") return next();
    const ip =
      c.req.header("cf-connecting-ip") ??
      c.req.header("x-forwarded-for")?.split(",")[0]?.trim() ??
      "local";
    const now = Date.now();
    const h = hits.get(ip);
    if (!h || now - h.windowStart > 60_000) hits.set(ip, { windowStart: now, count: 1 });
    else if (++h.count > limit) return c.json({ error: "Too many requests" }, 429);
    await next();
  });

  app.onError((err, c) => {
    if (err instanceof UpstreamError) {
      console.warn(`upstream ${err.status}: ${err.message}`);
      return c.json({ error: err.message }, err.status as any);
    }
    console.error("proxy error:", err instanceof Error ? err.message : "unknown");
    return c.json({ error: "Internal error" }, 500);
  });

  app.get("/health", (c) => c.json({ ok: true, plan: config.plan, keyConfigured: Boolean(config.apiKey) }));

  // App updates. The repo can be private, so the proxy reads the "dev-latest" release with its own
  // read-only token and hands the app a short-lived download link. The token never leaves the server.
  const ghRelease = async () => {
    if (!config.githubToken) throw new UpstreamError(503, "Updates are not configured");
    const res = await doFetch(`https://api.github.com/repos/${config.githubRepo}/releases/tags/dev-latest`, {
      headers: {
        Accept: "application/vnd.github+json",
        Authorization: `Bearer ${config.githubToken}`,
        "User-Agent": "livebags-proxy",
      },
    });
    if (!res.ok) throw new UpstreamError(res.status === 404 ? 404 : 502, "Release not found");
    return (await res.json()) as {
      body?: string;
      published_at?: string;
      assets?: { id: number; name: string }[];
    };
  };

  app.get("/v1/app/latest", async (c) => {
    const rel = await ghRelease();
    const commit = /\(([0-9a-f]{7})\)/.exec(rel.body ?? "")?.[1] ?? null;
    const apk = rel.assets?.find((a) => a.name === "livebags.apk");
    c.header("Cache-Control", "public, max-age=60");
    return c.json({
      commit,
      publishedAt: rel.published_at ?? null,
      downloadUrl: apk ? new URL("/v1/app/apk", c.req.url).toString() : null,
    });
  });

  app.get("/v1/app/apk", async (c) => {
    const rel = await ghRelease();
    const apk = rel.assets?.find((a) => a.name === "livebags.apk");
    if (!apk) throw new UpstreamError(404, "No APK in the latest build");
    const res = await doFetch(`https://api.github.com/repos/${config.githubRepo}/releases/assets/${apk.id}`, {
      headers: {
        Accept: "application/octet-stream",
        Authorization: `Bearer ${config.githubToken}`,
        "User-Agent": "livebags-proxy",
      },
      redirect: "manual",
    });
    const location = res.headers.get("location");
    if (!location) throw new UpstreamError(502, "Download unavailable");
    // GitHub answers with a signed, short-lived storage link; send the phone straight there.
    c.header("Cache-Control", "no-store");
    return c.redirect(location, 302);
  });

  app.get("/v1/prices", async (c) => {
    const addresses = [...new Set((c.req.query("addresses") ?? "").split(",").map((s) => s.trim()).filter(Boolean))];
    if (addresses.length === 0 || addresses.length > 30 || !addresses.every(isAddress)) {
      return c.json({ error: "Pass 1-30 Solana token addresses as ?addresses=a,b" }, 400);
    }
    const sorted = [...addresses].sort();
    const raw = await upstream(
      `/onchain/simple/networks/${NETWORK}/token_price/${sorted.join(",")}` +
        `?include_24hr_price_change=true&include_total_reserve_in_usd=true&include_inactive_source=true`,
      8_000,
    );
    return ok(c, { prices: normalizePrices(raw, addresses) });
  });

  app.get("/v1/token/:address", async (c) => {
    const address = c.req.param("address");
    if (!isAddress(address)) return c.json({ error: "Invalid token address" }, 400);
    const [tokenRaw, infoRaw] = await Promise.all([
      upstream(`/onchain/networks/${NETWORK}/tokens/${address}?include=top_pools`, 30_000),
      upstream(`/onchain/networks/${NETWORK}/tokens/${address}/info`, 10 * 60_000).catch(() => null),
    ]);
    return ok(c, { token: normalizeToken(address, tokenRaw, infoRaw) });
  });

  app.get("/v1/ohlcv/:pool", async (c) => {
    const pool = c.req.param("pool");
    if (!isAddress(pool)) return c.json({ error: "Invalid pool address" }, 400);
    const timeframe = c.req.query("timeframe") ?? "minute";
    const allowed: Record<string, number[]> = { minute: [1, 5, 15], hour: [1, 4, 12], day: [1] };
    const aggregate = Number(c.req.query("aggregate") ?? (timeframe === "minute" ? 5 : 1));
    if (!allowed[timeframe]?.includes(aggregate)) return c.json({ error: "Unsupported timeframe/aggregate" }, 400);
    const limit = Math.min(Math.max(Number(c.req.query("limit") ?? 96) || 96, 10), 300);
    const token = c.req.query("token");
    const tokenParam = token && isAddress(token) ? `&token=${token}` : "";
    const raw = await upstream(
      `/onchain/networks/${NETWORK}/pools/${pool}/ohlcv/${timeframe}?aggregate=${aggregate}&limit=${limit}&currency=usd${tokenParam}`,
      timeframe === "minute" ? 60_000 : 10 * 60_000,
    );
    return ok(c, { candles: normalizeOhlcv(raw) });
  });

  app.get("/v1/search", async (c) => {
    const q = (c.req.query("q") ?? "").trim();
    if (q.length < 2 || q.length > 64) return c.json({ error: "Query must be 2-64 characters" }, 400);
    const raw = await upstream(
      `/onchain/search/pools?query=${encodeURIComponent(q)}&network=${NETWORK}&include=base_token,quote_token`,
      60_000,
    );
    return ok(c, { results: normalizeSearch(raw).slice(0, 20) });
  });

  // Movers feed for the Discover screen: trending Solana pools, one entry per token.
  app.get("/v1/trending", async (c) => {
    const raw = await upstream(
      `/onchain/networks/${NETWORK}/trending_pools?include=base_token,quote_token&duration=1h`,
      60_000,
    );
    return ok(c, { results: normalizeSearch(raw).slice(0, 20) });
  });

  app.get("/v1/wallet/:address/holdings", async (c) => {
    const address = c.req.param("address");
    if (!isAddress(address)) return c.json({ error: "Invalid wallet address" }, 400);
    const raw = await upstream(`/onchain/wallets/${address}/balances?networks=${NETWORK}&per_page=50`, 30_000);
    return ok(c, normalizeHoldings(raw));
  });

  app.get("/v1/wallet/:address/pnl", async (c) => {
    const address = c.req.param("address");
    if (!isAddress(address)) return c.json({ error: "Invalid wallet address" }, 400);
    const raw = await upstream(`/onchain/wallets/${address}/pnl?networks=${NETWORK}&per_page=100`, 60_000);
    return ok(c, { tokens: normalizePnl(raw) });
  });

  // ---------------- Trading (Jupiter) ----------------
  const jupBase = config.jupiterApiKey ? "https://api.jup.ag/swap/v1" : "https://lite-api.jup.ag/swap/v1";
  const jupHeaders: Record<string, string> = { accept: "application/json", "content-type": "application/json" };
  if (config.jupiterApiKey) jupHeaders["x-api-key"] = config.jupiterApiKey;

  async function jupiter(path: string, init?: RequestInit): Promise<any> {
    const res = await doFetch(jupBase + path, { ...init, headers: jupHeaders });
    const text = await res.text();
    if (!res.ok) {
      let reason = `Jupiter returned ${res.status}`;
      try {
        const j = JSON.parse(text);
        if (typeof j?.error === "string") reason = j.error.slice(0, 160);
        else if (typeof j?.errorCode === "string") reason = j.errorCode;
      } catch {}
      throw new UpstreamError(res.status === 429 ? 429 : 502, reason);
    }
    return JSON.parse(text);
  }

  app.get("/v1/swap/quote", async (c) => {
    const inputMint = c.req.query("inputMint") ?? "";
    const outputMint = c.req.query("outputMint") ?? "";
    const amount = c.req.query("amount") ?? "";
    const slippageBps = Number(c.req.query("slippageBps") ?? 100);
    if (!isAddress(inputMint) || !isAddress(outputMint) || inputMint === outputMint) {
      return c.json({ error: "Pass two different token mints" }, 400);
    }
    if (!/^[1-9][0-9]{0,19}$/.test(amount)) return c.json({ error: "amount must be a positive integer in base units" }, 400);
    if (!Number.isInteger(slippageBps) || slippageBps < 10 || slippageBps > 1000) {
      return c.json({ error: "slippageBps must be 10-1000" }, 400);
    }
    const raw = await jupiter(
      `/quote?inputMint=${inputMint}&outputMint=${outputMint}&amount=${amount}&slippageBps=${slippageBps}&restrictIntermediateTokens=true`,
    );
    return c.json({ quote: normalizeQuote(raw), raw, asOf: new Date().toISOString() });
  });

  app.post("/v1/swap/tx", async (c) => {
    let body: any;
    try {
      body = await c.req.json();
    } catch {
      return c.json({ error: "JSON body required" }, 400);
    }
    const user = body?.userPublicKey;
    if (typeof user !== "string" || !isAddress(user) || typeof body?.quote !== "object" || body.quote === null) {
      return c.json({ error: "Pass { quote, userPublicKey }" }, 400);
    }
    const out = await jupiter("/swap", {
      method: "POST",
      body: JSON.stringify({
        quoteResponse: body.quote,
        userPublicKey: user,
        wrapAndUnwrapSol: true,
        dynamicComputeUnitLimit: true,
        prioritizationFeeLamports: { priorityLevelWithMaxLamports: { maxLamports: 1_000_000, priorityLevel: "high" } },
      }),
    });
    if (typeof out?.swapTransaction !== "string") throw new UpstreamError(502, "Jupiter returned no transaction");
    return c.json({ swapTransaction: out.swapTransaction, lastValidBlockHeight: out.lastValidBlockHeight ?? null });
  });

  app.get("/v1/tx/:signature", async (c) => {
    const sig = c.req.param("signature");
    if (!/^[1-9A-HJ-NP-Za-km-z]{64,90}$/.test(sig)) return c.json({ error: "Invalid signature" }, 400);
    const res = await doFetch(config.rpcUrl ?? "https://api.mainnet-beta.solana.com", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "getSignatureStatuses", params: [[sig], { searchTransactionHistory: true }] }),
    });
    if (!res.ok) throw new UpstreamError(502, `RPC returned ${res.status}`);
    const j: any = await res.json();
    const v = j?.result?.value?.[0];
    return c.json({ status: v?.confirmationStatus ?? null, failed: v ? v.err !== null : false });
  });

  // Seeker owner check: does this wallet hold a Seeker Genesis Token? (Solana Mobile's anti-sybil NFT.)
  const rpc = async (method: string, params: unknown[]) => {
    const res = await doFetch(config.rpcUrl ?? "https://api.mainnet-beta.solana.com", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ jsonrpc: "2.0", id: 1, method, params }),
    });
    if (!res.ok) throw new UpstreamError(502, `RPC returned ${res.status}`);
    const j: any = await res.json();
    if (j?.error) throw new UpstreamError(502, "RPC error");
    return j.result;
  };
  const seekerCache = new Map<string, { at: number; body: unknown }>();
  app.get("/v1/seeker/:owner", async (c) => {
    const owner = c.req.param("owner");
    if (!isAddress(owner)) return c.json({ error: "Invalid address" }, 400);
    const hit = seekerCache.get(owner);
    if (hit && Date.now() - hit.at < 10 * 60_000) return c.json(hit.body);
    const sgt = await findSeekerGenesisToken(rpc, owner);
    const body = { owner, seeker: sgt !== null, memberNumber: sgt?.memberNumber ?? null, mint: sgt?.mint ?? null };
    seekerCache.set(owner, { at: Date.now(), body });
    return c.json(body);
  });

  // What a wallet holds of one token right now (sum over its token accounts, both token programs).
  app.get("/v1/wallet/:owner/token/:mint", async (c) => {
    const owner = c.req.param("owner"), mint = c.req.param("mint");
    if (!isAddress(owner) || !isAddress(mint)) return c.json({ error: "Invalid address" }, 400);
    const res = await rpc("getTokenAccountsByOwner", [owner, { mint }, { commitment: "confirmed", encoding: "jsonParsed" }]);
    let raw = 0n;
    let decimals: number | null = null;
    for (const a of res?.value ?? []) {
      const ta = a?.account?.data?.parsed?.info?.tokenAmount;
      if (!ta) continue;
      raw += BigInt(ta.amount);
      decimals = ta.decimals;
    }
    return c.json({ owner, mint, raw: raw.toString(), decimals });
  });

  // Exactly what a confirmed transaction moved for one wallet: token change for a mint, and its SOL
  // change (lamports, after fees, including any wrapped SOL it still holds).
  app.get("/v1/tx/:signature/delta", async (c) => {
    const sig = c.req.param("signature");
    const owner = c.req.query("owner") ?? "", mint = c.req.query("mint") ?? "";
    if (!/^[1-9A-HJ-NP-Za-km-z]{64,90}$/.test(sig)) return c.json({ error: "Invalid signature" }, 400);
    if (!isAddress(owner) || !isAddress(mint)) return c.json({ error: "Invalid address" }, 400);
    const tx = await rpc("getTransaction", [sig, { commitment: "confirmed", encoding: "jsonParsed", maxSupportedTransactionVersion: 0 }]);
    if (!tx) return c.json({ error: "Transaction not found yet" }, 404);
    return c.json({ signature: sig, ...txDelta(tx, owner, mint) });
  });

  // Is this mint a Seeker Genesis Token? (one getAccountInfo; used to self-check against mainnet)
  app.get("/v1/seeker-mint/:mint", async (c) => {
    const mint = c.req.param("mint");
    if (!isAddress(mint)) return c.json({ error: "Invalid address" }, 400);
    const info = await rpc("getAccountInfo", [mint, { commitment: "confirmed", encoding: "base64" }]);
    const v = info?.value;
    const decoded = v && v.owner === TOKEN_2022_PROGRAM_ADDRESS ? decodeSgtMint(Uint8Array.from(Buffer.from(v.data[0], "base64"))) : null;
    return c.json({ mint, seekerGenesisToken: decoded !== null, memberNumber: decoded ? Number(decoded.memberNumber) : null });
  });

  app.notFound((c) => c.json({ error: "Not found" }, 404));
  return app;
}

export function configFromEnv(env: Record<string, string | undefined>): ProxyConfig {
  const plan = env.COINGECKO_PLAN === "demo" ? "demo" : "pro";
  return {
    apiKey: (env.COINGECKO_API_KEY ?? "").trim(),
    plan,
    jupiterApiKey: env.JUPITER_API_KEY || undefined,
    rpcUrl: env.SOLANA_RPC_URL || undefined,
    githubToken: env.GITHUB_TOKEN?.trim() || undefined,
    githubRepo: env.GITHUB_REPO || "livebags-team/livebags",
  };
}
