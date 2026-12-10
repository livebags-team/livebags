// Synthetic CoinGecko-shaped payloads (documented field names, made-up values) — no key needed.
import { test } from "node:test";
import assert from "node:assert/strict";
import { createApp } from "../src/proxy.js";
import { normalizeOhlcv, normalizePnl, normalizePrices, normalizeSearch, normalizeToken } from "../src/normalize.js";

const BONK = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263";
const WSOL = "So11111111111111111111111111111111111111112";
const POOL = "6oFWm7KPLfxnwMb3z5xwBoXNSPP3JJyirAPqPSiVcnsp";
const KEY = "test-key-should-never-leak";

test("normalizePrices parses string values and keeps requested addresses", () => {
  const raw = { data: { attributes: {
    token_prices: { [BONK]: "0.0000231", [WSOL]: "142.5" },
    h24_price_change_percentage: { [BONK]: "-3.25" },
    total_reserve_in_usd: { [BONK]: "1200000.5" },
  } } };
  const out = normalizePrices(raw, [BONK, WSOL]);
  assert.equal(out[BONK].priceUsd, 0.0000231);
  assert.equal(out[BONK].change24hPct, -3.25);
  assert.equal(out[BONK].liquidityUsd, 1200000.5);
  assert.equal(out[WSOL].priceUsd, 142.5);
  assert.equal(out[WSOL].change24hPct, null);
});

test("normalizeToken picks the deepest pool and safety facts", () => {
  const tokenRaw = {
    data: { attributes: { name: "Bonk", symbol: "BONK", image_url: "https://img/bonk.png", price_usd: "0.00002", volume_usd: { h24: "5000" }, total_reserve_in_usd: "900" } },
    included: [
      { id: "solana_A", type: "pool", attributes: { address: "A", name: "BONK / SOL", reserve_in_usd: "100" }, relationships: { dex: { data: { id: "raydium" } } } },
      { id: "solana_B", type: "pool", attributes: { address: "B", name: "BONK / USDC", reserve_in_usd: "800" }, relationships: { dex: { data: { id: "orca" } } } },
    ],
  };
  const infoRaw = { data: { attributes: { gt_score: "88.1", mint_authority: null, freeze_authority: null, holders: { count: 900000, distribution_percentage: { top_10: "12.5" } } } } };
  const t = normalizeToken(BONK, tokenRaw, infoRaw);
  assert.equal(t.symbol, "BONK");
  assert.equal(t.topPool?.address, "B");
  assert.equal(t.topPool?.dex, "orca");
  assert.equal(t.safety.gtScore, 88.1);
  assert.equal(t.safety.top10Pct, 12.5);
  assert.equal(t.safety.mintAuthority, null);
});

test("normalizeOhlcv returns oldest first and drops bad rows", () => {
  const raw = { data: { attributes: { ohlcv_list: [[300, 3, 3, 3, 3, 1], [100, 1, 1, 1, 1, 1], ["x"], [200, 2, 2, 2, 2, null]] } } };
  const c = normalizeOhlcv(raw);
  assert.deepEqual(c.map((x) => x.t), [100, 200, 300]);
  assert.equal(c[1].v, 0);
});

test("normalizeSearch flips SOL-based pools to the real token and dedupes", () => {
  const raw = {
    data: [
      { id: "solana_P1", attributes: { address: "P1", name: "SOL / BONK", quote_token_price_usd: "0.00002", reserve_in_usd: "10" }, relationships: { base_token: { data: { id: `solana_${WSOL}` } }, quote_token: { data: { id: `solana_${BONK}` } } } },
      { id: "solana_P2", attributes: { address: "P2", name: "BONK / SOL", base_token_price_usd: "0.000021", reserve_in_usd: "500" }, relationships: { base_token: { data: { id: `solana_${BONK}` } }, quote_token: { data: { id: `solana_${WSOL}` } } } },
    ],
    included: [{ id: `solana_${BONK}`, type: "token", attributes: { name: "Bonk", symbol: "BONK", image_url: "missing.png" } }],
  };
  const hits = normalizeSearch(raw);
  assert.equal(hits.length, 1);
  assert.equal(hits[0].address, BONK);
  assert.equal(hits[0].poolAddress, "P2");
  assert.equal(hits[0].imageUrl, null);
});

test("normalizePnl treats a 0.0 average buy price as unknown", () => {
  const raw = { data: { attributes: { token_stats: [
    { address: BONK, symbol: "BONK", average_buy_price_usd: "0.0000180", total_buy_count: 3 },
    { address: WSOL, symbol: "SOL", average_buy_price_usd: "0.0", total_buy_count: 0 },
  ] } } };
  const p = normalizePnl(raw);
  assert.equal(p[0].averageBuyPriceUsd, 0.000018);
  assert.equal(p[1].averageBuyPriceUsd, null);
});

function fakeFetch(calls: { url: string; headers: Record<string, string> }[], status = 200) {
  return (async (url: string | URL, init?: RequestInit) => {
    calls.push({ url: String(url), headers: (init?.headers ?? {}) as Record<string, string> });
    const body = { data: { attributes: { token_prices: { [BONK]: "0.00002" }, h24_price_change_percentage: { [BONK]: "1.5" } } } };
    return new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
  }) as typeof fetch;
}

test("prices route sends the key upstream, caches, and never returns it", async () => {
  const calls: { url: string; headers: Record<string, string> }[] = [];
  const app = createApp({ apiKey: KEY, plan: "pro", fetchImpl: fakeFetch(calls) });
  const r1 = await app.request(`/v1/prices?addresses=${BONK}`);
  const text = await r1.text();
  assert.equal(r1.status, 200);
  assert.ok(!text.includes(KEY));
  const body = JSON.parse(text);
  assert.equal(body.prices[BONK].priceUsd, 0.00002);
  assert.equal(body.attribution, "Data by CoinGecko API");
  assert.equal(calls[0].headers["x-cg-pro-api-key"], KEY);
  assert.ok(calls[0].url.startsWith("https://pro-api.coingecko.com/api/v3/onchain/simple/networks/solana/token_price/"));
  await app.request(`/v1/prices?addresses=${BONK}`);
  assert.equal(calls.length, 1, "second call should be served from cache");
});

test("demo plan uses the public host and demo header", async () => {
  const calls: { url: string; headers: Record<string, string> }[] = [];
  const app = createApp({ apiKey: KEY, plan: "demo", fetchImpl: fakeFetch(calls) });
  await app.request(`/v1/prices?addresses=${BONK}`);
  assert.ok(calls[0].url.startsWith("https://api.coingecko.com/api/v3/"));
  assert.equal(calls[0].headers["x-cg-demo-api-key"], KEY);
});

test("bad input is rejected before any upstream call", async () => {
  const calls: { url: string; headers: Record<string, string> }[] = [];
  const app = createApp({ apiKey: KEY, plan: "pro", fetchImpl: fakeFetch(calls) });
  assert.equal((await app.request(`/v1/prices?addresses=not-an-address`)).status, 400);
  assert.equal((await app.request(`/v1/ohlcv/${POOL}?timeframe=minute&aggregate=7`)).status, 400);
  assert.equal((await app.request(`/v1/search?q=a`)).status, 400);
  assert.equal((await app.request(`/v1/anything-else`)).status, 404);
  assert.equal(calls.length, 0);
});

test("upstream auth failure maps to 402 without leaking details", async () => {
  const app = createApp({ apiKey: KEY, plan: "pro", fetchImpl: fakeFetch([], 401) });
  const r = await app.request(`/v1/wallet/${BONK}/pnl`);
  assert.equal(r.status, 402);
  assert.ok(!(await r.text()).includes(KEY));
});

test("missing key returns 503 and health reports it", async () => {
  const app = createApp({ apiKey: "", plan: "pro", fetchImpl: fakeFetch([]) });
  assert.equal((await app.request(`/v1/prices?addresses=${BONK}`)).status, 503);
  const h = await (await app.request(`/health`)).json();
  assert.equal(h.keyConfigured, false);
});

test("trending route maps pools to one hit per token", async () => {
  const calls: { url: string; headers: Record<string, string> }[] = [];
  const fetchImpl = (async (url: string | URL) => {
    calls.push({ url: String(url), headers: {} });
    const body = {
      data: [{ id: "solana_P2", attributes: { address: "P2", name: "BONK / SOL", base_token_price_usd: "0.00002", reserve_in_usd: "500", price_change_percentage: { h24: "12.5" } }, relationships: { base_token: { data: { id: `solana_${BONK}` } }, quote_token: { data: { id: `solana_${WSOL}` } } } }],
      included: [{ id: `solana_${BONK}`, type: "token", attributes: { name: "Bonk", symbol: "BONK", image_url: "https://img/bonk.png" } }],
    };
    return new Response(JSON.stringify(body), { status: 200 });
  }) as typeof fetch;
  const app = createApp({ apiKey: KEY, plan: "demo", fetchImpl });
  const r = await app.request("/v1/trending");
  const body = await r.json();
  assert.equal(r.status, 200);
  assert.equal(body.results[0].symbol, "BONK");
  assert.equal(body.results[0].change24hPct, 12.5);
  assert.ok(calls[0].url.includes("/onchain/networks/solana/trending_pools"));
});

test("swap quote validates input and passes the raw quote through", async () => {
  const calls: string[] = [];
  const fetchImpl = (async (url: string | URL) => {
    calls.push(String(url));
    return new Response(JSON.stringify({
      inputMint: WSOL, outputMint: BONK, inAmount: "100000000", outAmount: "5300000000000",
      otherAmountThreshold: "5247000000000", priceImpactPct: "0.0012", slippageBps: 100,
      routePlan: [{ swapInfo: { label: "Raydium" } }, { swapInfo: { label: "Raydium" } }, { swapInfo: { label: "Orca" } }],
    }), { status: 200 });
  }) as typeof fetch;
  const app = createApp({ apiKey: KEY, plan: "demo", fetchImpl });
  assert.equal((await app.request(`/v1/swap/quote?inputMint=${WSOL}&outputMint=${WSOL}&amount=1`)).status, 400);
  assert.equal((await app.request(`/v1/swap/quote?inputMint=${WSOL}&outputMint=${BONK}&amount=1.5`)).status, 400);
  const r = await app.request(`/v1/swap/quote?inputMint=${WSOL}&outputMint=${BONK}&amount=100000000&slippageBps=100`);
  const b = await r.json();
  assert.equal(r.status, 200);
  assert.equal(b.quote.outAmount, "5300000000000");
  assert.equal(b.quote.minOutAmount, "5247000000000");
  assert.ok(Math.abs(b.quote.priceImpactPct - 0.12) < 1e-9);
  assert.deepEqual(b.quote.route, ["Raydium", "Orca"]);
  assert.equal(b.raw.otherAmountThreshold, "5247000000000");
  assert.ok(calls[0].startsWith("https://lite-api.jup.ag/swap/v1/quote?"));
});

test("swap tx requires a quote and a valid public key", async () => {
  const fetchImpl = (async () => new Response(JSON.stringify({ swapTransaction: "AQID", lastValidBlockHeight: 42 }), { status: 200 })) as typeof fetch;
  const app = createApp({ apiKey: KEY, plan: "demo", fetchImpl });
  const bad = await app.request("/v1/swap/tx", { method: "POST", body: JSON.stringify({ quote: {}, userPublicKey: "nope" }), headers: { "content-type": "application/json" } });
  assert.equal(bad.status, 400);
  const ok = await app.request("/v1/swap/tx", { method: "POST", body: JSON.stringify({ quote: { a: 1 }, userPublicKey: BONK }), headers: { "content-type": "application/json" } });
  assert.equal(ok.status, 200);
  assert.equal((await ok.json()).swapTransaction, "AQID");
});

test("app updates: latest build and APK link come from the private release via the server token", async () => {
  const seen: { url: string; auth: string | null }[] = [];
  const fetchImpl = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    const headers = new Headers(init?.headers);
    seen.push({ url, auth: headers.get("authorization") });
    if (url.endsWith("/releases/tags/dev-latest")) {
      return new Response(JSON.stringify({ body: "Build (abc1234)", published_at: "2026-12-10T19:00:00Z", assets: [{ id: 42, name: "livebags.apk" }] }), { status: 200 });
    }
    if (url.endsWith("/releases/assets/42")) {
      return new Response(null, { status: 302, headers: { location: "https://objects.example/signed-apk" } });
    }
    return new Response("nope", { status: 404 });
  }) as typeof fetch;
  const app = createApp({ apiKey: "k", plan: "demo", fetchImpl, githubToken: "gh-test", githubRepo: "o/r" });
  const latest = await (await app.request("http://proxy.test/v1/app/latest")).json();
  assert.equal(latest.commit, "abc1234");
  assert.equal(latest.downloadUrl, "http://proxy.test/v1/app/apk");
  const apk = await app.request("http://proxy.test/v1/app/apk");
  assert.equal(apk.status, 302);
  assert.equal(apk.headers.get("location"), "https://objects.example/signed-apk");
  assert.ok(seen.every((s) => s.auth === "Bearer gh-test"));
  // Without a token the endpoints say so instead of failing oddly.
  const off = createApp({ apiKey: "k", plan: "demo", fetchImpl });
  assert.equal((await off.request("http://proxy.test/v1/app/latest")).status, 503);
});
