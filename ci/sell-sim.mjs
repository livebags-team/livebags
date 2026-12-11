// One-off check (throwaway branch): builds LiveBags sell transactions through the hosted proxy exactly as
// the app does, then SIMULATES them on mainnet with signature checks off. Nothing is signed or sent.
const PROXY = "https://livebags-proxy.vercel.app";
const RPC = "https://api.mainnet-beta.solana.com";
const BONK = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263";
const WSOL = "So11111111111111111111111111111111111111112";
const SYSTEM = "11111111111111111111111111111111";
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const out = [];
const log = (s) => { console.log(s); out.push(s); };

async function rpc(method, params, tries = 5) {
  for (let i = 0; i < tries; i++) {
    const r = await fetch(RPC, { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ jsonrpc: "2.0", id: 1, method, params }) });
    if (r.status === 429) { await sleep(2000 * (i + 1)); continue; }
    const j = await r.json();
    if (j.error) throw new Error(method + ": " + JSON.stringify(j.error));
    return j.result;
  }
  throw new Error(method + ": rate limited");
}

async function findSmallHolder() {
  const sigs = await rpc("getSignaturesForAddress", [BONK, { limit: 60 }]);
  for (const s of sigs) {
    if (s.err) continue;
    await sleep(250);
    const tx = await rpc("getTransaction", [s.signature, { maxSupportedTransactionVersion: 0, encoding: "jsonParsed" }]).catch(() => null);
    for (const b of tx?.meta?.postTokenBalances ?? []) {
      if (b.mint !== BONK || !b.owner) continue;
      const ui = Number(b.uiTokenAmount.uiAmount ?? 0);
      if (ui < 50_000 || ui > 50_000_000) continue;
      const acc = await rpc("getAccountInfo", [b.owner, { encoding: "base64" }]);
      if (!acc?.value || acc.value.owner !== SYSTEM || acc.value.lamports < 20_000_000) continue;
      const tas = await rpc("getTokenAccountsByOwner", [b.owner, { mint: BONK }, { encoding: "jsonParsed" }]);
      const raw = tas.value.reduce((n, a) => n + BigInt(a.account.data.parsed.info.tokenAmount.amount), 0n);
      if (raw > 0n && tas.value.length === 1) return { owner: b.owner, raw, sig: s.signature };
    }
  }
  throw new Error("no suitable holder found");
}

async function quote(amount) {
  const r = await fetch(`${PROXY}/v1/swap/quote?inputMint=${BONK}&outputMint=${WSOL}&amount=${amount}&slippageBps=100`);
  const j = await r.json();
  if (!r.ok) throw new Error("quote " + r.status + " " + JSON.stringify(j));
  return j;
}
async function buildTx(q, user) {
  const r = await fetch(`${PROXY}/v1/swap/tx`, { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ quote: q.raw, userPublicKey: user }) });
  const j = await r.json();
  if (!r.ok) throw new Error("tx " + r.status + " " + JSON.stringify(j));
  return j.swapTransaction;
}
async function simulate(b64) {
  const r = await rpc("simulateTransaction", [b64, { encoding: "base64", sigVerify: false, replaceRecentBlockhash: true, commitment: "confirmed" }]);
  const logs = r.value.logs ?? [];
  const hint = logs.filter((l) => /insufficient|error|failed/i.test(l)).slice(0, 3);
  return { err: r.value.err, units: r.value.unitsConsumed, hint };
}

const h = await findSmallHolder();
log(`Holder (public, picked from a recent BONK transfer): ${h.owner.slice(0, 4)}…${h.owner.slice(-4)}, BONK base units held: ${h.raw}`);

const cases = [
  ["A. sell the exact amount held (what a correct bag amount gives)", h.raw],
  ["B. sell 0.5% MORE than held (bag amount recorded from a quote that over-estimated the fill)", h.raw + h.raw / 200n],
  ["C. sell 0.5% LESS than held", h.raw - h.raw / 200n],
];
for (const [name, amt] of cases) {
  try {
    const q = await quote(amt.toString());
    const tx = await buildTx(q, h.owner);
    const bytes = Buffer.from(tx, "base64").length;
    await sleep(500);
    const s = await simulate(tx);
    log(`${name}: quote ok (out ${q.quote.outAmount} lamports, min ${q.quote.minOutAmount}, route ${q.quote.route.join(" > ")}); unsigned tx ${bytes} bytes; simulation ${s.err ? "FAILED " + JSON.stringify(s.err) + " " + s.hint.join(" | ") : "OK (" + s.units + " CU)"}`);
  } catch (e) {
    log(`${name}: ERROR ${e.message}`);
  }
}

// Confirmation step the app uses after the wallet sends: /v1/tx/:sig on a real confirmed signature.
const st = await (await fetch(`${PROXY}/v1/tx/${h.sig}`)).json();
log(`D. /v1/tx status for a known confirmed transaction: ${JSON.stringify(st)}`);

// How far a buy fill can drift from the quote: buy quote outAmount vs minimum (the app records outAmount as the bag size).
const bq = await (await fetch(`${PROXY}/v1/swap/quote?inputMint=${WSOL}&outputMint=${BONK}&amount=10000000&slippageBps=100`)).json();
log(`E. buy 0.01 SOL of BONK: quoted ${bq.quote.outAmount}, guaranteed minimum ${bq.quote.minOutAmount} (the fill can land anywhere from the minimum up)`);

import("node:fs").then((fs) => process.env.GITHUB_STEP_SUMMARY && fs.appendFileSync(process.env.GITHUB_STEP_SUMMARY, out.map((l) => "- " + l).join("\n") + "\n"));
