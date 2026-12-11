import { test } from "node:test";
import assert from "node:assert/strict";
import { base58Encode, decodeSgtMint, SGT_GROUP_ADDRESS, TOKEN_2022_PROGRAM_ADDRESS } from "../src/seeker.js";
import { createApp } from "../src/proxy.js";

const ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
function b58decode(s: string): Uint8Array {
  let n = 0n;
  for (const ch of s) n = n * 58n + BigInt(ALPHABET.indexOf(ch));
  const out: number[] = [];
  while (n > 0n) { out.unshift(Number(n & 0xffn)); n >>= 8n; }
  for (const ch of s) { if (ch !== "1") break; out.unshift(0); }
  return Uint8Array.from(out);
}

function mintBytes(group: string, metadata: string, member: bigint): Uint8Array {
  const buf = new Uint8Array(166 + 4 + 64 + 4 + 72);
  buf[165] = 1; // account type: mint
  const dv = new DataView(buf.buffer);
  let o = 166;
  dv.setUint16(o, 18, true); dv.setUint16(o + 2, 64, true); buf.set(b58decode(metadata), o + 4 + 32); o += 4 + 64;
  dv.setUint16(o, 23, true); dv.setUint16(o + 2, 72, true); buf.set(b58decode(group), o + 4 + 32); dv.setBigUint64(o + 4 + 64, member, true);
  return buf;
}

test("base58 round-trips real addresses", () => {
  for (const a of [SGT_GROUP_ADDRESS, TOKEN_2022_PROGRAM_ADDRESS, "So11111111111111111111111111111111111111112"]) {
    assert.equal(base58Encode(b58decode(a)), a);
  }
});

test("SGT mints decode; look-alikes do not", () => {
  assert.equal(decodeSgtMint(mintBytes(SGT_GROUP_ADDRESS, SGT_GROUP_ADDRESS, 4242n))?.memberNumber, 4242n);
  const other = "So11111111111111111111111111111111111111112";
  assert.equal(decodeSgtMint(mintBytes(other, SGT_GROUP_ADDRESS, 1n)), null);
  assert.equal(decodeSgtMint(mintBytes(SGT_GROUP_ADDRESS, other, 1n)), null);
  assert.equal(decodeSgtMint(new Uint8Array(100)), null);
});

test("/v1/seeker reports the holder's SGT", async () => {
  const sgtMint = "5mXbkqKz883aufhAsx3p5Z1NcvD2ppZbdTTznM6oUKLj";
  const data = Buffer.from(mintBytes(SGT_GROUP_ADDRESS, SGT_GROUP_ADDRESS, 77n)).toString("base64");
  const fetchImpl = (async (_: RequestInfo | URL, init?: RequestInit) => {
    const { method } = JSON.parse(String(init?.body));
    const result = method === "getTokenAccountsByOwner"
      ? { value: [{ account: { data: { parsed: { info: { mint: sgtMint, tokenAmount: { amount: "1" } } } } } }] }
      : { value: [{ owner: TOKEN_2022_PROGRAM_ADDRESS, data: [data, "base64"] }] };
    return new Response(JSON.stringify({ jsonrpc: "2.0", id: 1, result }), { status: 200 });
  }) as typeof fetch;
  const app = createApp({ apiKey: "k", plan: "demo", fetchImpl });
  const body = await (await app.request("http://p.test/v1/seeker/9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM")).json();
  assert.deepEqual(body, { owner: "9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM", seeker: true, memberNumber: 77, mint: sgtMint });
});

test("tx delta: what the wallet really got from a swap", async () => {
  const { txDelta } = await import("../src/delta.js");
  const owner = "9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM";
  const mint = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263";
  const tx = {
    transaction: { message: { accountKeys: [{ pubkey: owner }, { pubkey: "Other111111111111111111111111111111111111111" }] } },
    meta: {
      err: null, fee: 5000,
      preBalances: [2_000_000_000, 1], postBalances: [1_989_995_000, 1],
      preTokenBalances: [{ owner, mint, uiTokenAmount: { amount: "100", decimals: 5 } }],
      postTokenBalances: [{ owner, mint, uiTokenAmount: { amount: "31700100", decimals: 5 } }, { owner: "x", mint, uiTokenAmount: { amount: "9", decimals: 5 } }],
    },
  };
  const d = txDelta(tx, owner, mint);
  assert.equal(d.tokenDeltaRaw, "31700000");
  assert.equal(d.decimals, 5);
  assert.equal(d.solDeltaLamports, "-10005000");
  assert.equal(d.failed, false);
});
