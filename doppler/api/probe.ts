import type { VercelRequest, VercelResponse } from '@vercel/node';
import { getAddresses } from '@whetstone-research/doppler-sdk/evm';
import { clientFor, buildSwap, buildTrade } from '../core/evm.js';
import { encodeAbiParameters, keccak256, parseAbiParameters, pad, toHex, erc20Abi, encodeFunctionData, concat } from 'viem';
import { chainByKey } from '../core/chains.js';
import { cors, q, run } from './_lib.js';

// GET /api/probe?chain=base&blocks=500 — diagnostics: can the API read Doppler's Airlock logs on this chain?
export default async function handler(req: VercelRequest, res: VercelResponse) {
  if (cors(req, res)) return;
  await run(res, async () => {
    const chain = chainByKey(q(req, 'chain') ?? 'base');
    const client = clientFor(chain);
    const txh = q(req, 'tx');
    if (txh && /^0x[0-9a-fA-F]{64}$/.test(txh)) {
      const [tx, rc] = await Promise.all([client.getTransaction({ hash: txh as `0x${string}` }), client.getTransactionReceipt({ hash: txh as `0x${string}` })]);
      return { to: tx.to, from: tx.from, selector: tx.input.slice(0, 10), input: q(req, 'input') ? tx.input : undefined, logs: rc.logs.map((l) => ({ address: l.address, topic0: l.topics[0], topics: l.topics })) };
    }
    const latest = await client.getBlockNumber();
    const meta = q(req, 'meta');
    if (meta && /^0x[0-9a-fA-F]{40}$/.test(meta)) {
      const uriAbi = [{ type: 'function', name: 'tokenURI', stateMutability: 'view', inputs: [], outputs: [{ type: 'string' }] }] as const;
      const uri = await client.readContract({ address: meta as `0x${string}`, abi: uriAbi, functionName: 'tokenURI' }).catch((e: Error) => 'ERR ' + e.message.split('\n')[0]);
      const gt = await fetch(`https://api.geckoterminal.com/api/v2/networks/${chain.geckoNetwork}/tokens/${meta.toLowerCase()}`).then(async (r) => ({ status: r.status, body: (await r.text()).slice(0, 600) })).catch((e: Error) => ({ status: 0, body: e.message }));
      const ipfs = String(uri).startsWith('ipfs://') ? await Promise.all(['https://magic.decentralized-content.com/ipfs/', 'https://gateway.pinata.cloud/ipfs/', 'https://4everland.io/ipfs/', 'https://nftstorage.link/ipfs/', 'https://ipfs.filebase.io/ipfs/'].map(async (g) => {
        const t0 = Date.now();
        try { const r = await fetch(g + String(uri).slice(7), { signal: AbortSignal.timeout(8000) }); return { g, status: r.status, ms: Date.now() - t0, body: (await r.text()).slice(0, 300) }; }
        catch (e) { return { g, err: (e as Error).message, ms: Date.now() - t0 }; }
      })) : null;
      return { uri: String(uri).slice(0, 400), ipfs, gt };
    }
    const phone = q(req, 'simulatePhone');
    if (phone && /^0x[0-9a-fA-F]{40}$/.test(phone)) {
      // Dry-runs the phone wallet's routes with eth_call: a buy paid in plain ETH, and a sale paid out as
      // ETH to another address (the main wallet). A throwaway wallet gets ETH (and, for the sale, tokens and
      // allowances) through state overrides. Nothing is signed or sent.
      const addrs = getAddresses(chain.id);
      const W = '0x000000000000000000000000000000000000bEEF' as `0x${string}`;
      const MAIN = '0x000000000000000000000000000000000000cAFE' as `0x${string}`;
      const token = phone as `0x${string}`;
      const permit2 = addrs.permit2 as `0x${string}`, ur = addrs.universalRouter as `0x${string}`;
      const slotU = (key: `0x${string}`, n: bigint) => keccak256(encodeAbiParameters(parseAbiParameters('address, uint256'), [key, n]));
      const slot = (key: `0x${string}`, s: `0x${string}`) => keccak256(encodeAbiParameters(parseAbiParameters('address, bytes32'), [key, s]));
      const fail = (e: Error & { details?: string; shortMessage?: string }) => ({ ok: false, error: e.shortMessage ?? e.details ?? e.message.split('\n')[0] });
      const buyAmt = 10n ** 15n; // 0.001 ETH
      const buy = await buildTrade(chain.key, token, 'buy', buyAmt, W, { eth: true, slippageBps: 1500 }).catch((e: Error) => ({ error: e.message.split('\n')[0] }) as const);
      if ('error' in buy) return { token, buy: { result: { ok: false, error: `quote: ${buy.error}` } }, sell: { result: null } };
      const bswap = buy.steps.find((x) => x.kind === 'swap')!;
      const buyResult = await client.call({ account: W, to: bswap.to, data: bswap.data, value: BigInt(bswap.value), stateOverride: [{ address: W, balance: 10n ** 18n }] })
        .then(() => ({ ok: true })).catch(fail);
      // Find where the token keeps balances: an OpenZeppelin-style mapping in a low slot, or Solady's seeded slots.
      const sellAmt = BigInt(buy.quote.amountOut) || 10n ** 18n;
      const soladyBal = keccak256(concat([W, '0x0000000000000000', '0x87a211a2']));
      const soladyAllow = keccak256(concat([W, '0x0000000000000000', '0x7f5e9f20', permit2]));
      const layouts: Array<{ name: string; bal: `0x${string}`; allow: `0x${string}` }> = [
        ...Array.from({ length: 12 }, (_, i) => ({ name: `mapping slot ${i}`, bal: slotU(W, BigInt(i)), allow: slot(permit2, slotU(W, BigInt(i) + 1n)) })),
        { name: 'solady', bal: soladyBal, allow: soladyAllow },
      ];
      let layout: (typeof layouts)[number] | null = null;
      for (const l of layouts) {
        const v = await client.call({ to: token, data: encodeFunctionData({ abi: erc20Abi, functionName: 'balanceOf', args: [W] }), stateOverride: [{ address: token, stateDiff: [{ slot: l.bal, value: pad(toHex(sellAmt)) }] }] }).catch(() => null);
        if (v?.data && BigInt(v.data) === sellAmt) { layout = l; break; }
      }
      let sellResult: unknown = { ok: false, error: 'balance slot not found' };
      let sellSteps: string[] = [];
      let ethOut: boolean | null = null;
      if (layout) {
        // A new launch may hold little ETH yet (sellers can only take out what buyers put in), so step the
        // sale size down until the pool can quote it.
        let sell: Awaited<ReturnType<typeof buildTrade>> | { error: string } = { error: 'no size quoted' };
        let soldAmt = sellAmt;
        for (const div of [1n, 10n, 100n, 1000n, 10000n]) {
          soldAmt = sellAmt / div;
          sell = await buildTrade(chain.key, token, 'sell', soldAmt, W, { eth: true, recipient: MAIN, slippageBps: 1500 }).catch((e: Error) => ({ error: e.message.split('\n')[0] }) as const);
          if (!('error' in sell)) break;
        }
        if ('error' in sell) return { token, buy: { steps: buy.steps.map((x) => x.kind), ethIn: buy.ethIn, quote: buy.quote, result: buyResult }, sell: { layout: layout.name, result: { ok: false, error: `quote: ${sell.error}` } } };
        sellSteps = sell.steps.map((x) => x.kind);
        ethOut = sell.ethOut;
        const sswap = sell.steps.find((x) => x.kind === 'swap')!;
        const packed = ((1n << 160n) - 1n) | (BigInt(Math.floor(Date.now() / 1000) + 86400) << 160n);
        const p2Slot = slot(ur, slot(token, slotU(W, 1n)));
        sellResult = await client.call({
          account: W, to: sswap.to, data: sswap.data, value: 0n,
          stateOverride: [
            { address: token, stateDiff: [{ slot: layout.bal, value: pad(toHex(soldAmt)) }, { slot: layout.allow, value: pad(toHex((1n << 256n) - 1n)) }] },
            { address: permit2, stateDiff: [{ slot: p2Slot, value: pad(toHex(packed)) }] },
            { address: W, balance: 10n ** 18n },
          ],
        }).then(() => ({ ok: true, soldTokens: soldAmt.toString(), ethOutQuoted: sell.quote.amountOut })).catch(fail);
      }
      const balSlotN = layout?.name ?? null;
      return { token, buy: { steps: buy.steps.map((x) => x.kind), ethIn: buy.ethIn, quote: buy.quote, result: buyResult }, sell: { layout: balSlotN, steps: sellSteps, ethOut, result: sellResult } };
    }
    const sim = q(req, 'simulateBuy');
    if (sim && /^0x[0-9a-fA-F]{40}$/.test(sim)) {
      // Dry-run a buy through our own swap builder with eth_call and state overrides that give a throwaway
      // wallet 0.01 WETH plus Permit2 allowances. Nothing is signed or sent.
      const addrs = getAddresses(chain.id);
      const W = '0x000000000000000000000000000000000000bEEF' as `0x${string}`;
      const weth = chain.wrappedNative, permit2 = addrs.permit2 as `0x${string}`, ur = addrs.universalRouter as `0x${string}`;
      const slot = (key: `0x${string}`, s: `0x${string}`) => keccak256(encodeAbiParameters(parseAbiParameters('address, bytes32'), [key, s]));
      const slotU = (key: `0x${string}`, n: bigint) => keccak256(encodeAbiParameters(parseAbiParameters('address, uint256'), [key, n]));
      const amount = 10n ** 16n;
      const balSlot = slotU(W, 3n);
      const allowSlot = slot(permit2, slotU(W, 4n));
      const p2Slot = slot(ur, slot(weth, slotU(W, 1n)));
      const packed = ((1n << 160n) - 1n) | (BigInt(Math.floor(Date.now() / 1000) + 86400) << 160n);
      const { steps, quote } = await buildSwap(chain.key, sim as `0x${string}`, 'buy', amount, W, 500);
      const swap = steps.find((x) => x.kind === 'swap')!;
      const out = await client.call({
        account: W, to: swap.to, data: swap.data, value: BigInt(swap.value),
        stateOverride: [
          { address: weth, stateDiff: [{ slot: balSlot, value: pad(toHex(amount * 10n)) }, { slot: allowSlot, value: pad(toHex((1n << 256n) - 1n)) }] },
          { address: permit2, stateDiff: [{ slot: p2Slot, value: pad(toHex(packed)) }] },
          { address: W, balance: 10n ** 18n },
        ],
      }).then(() => ({ ok: true })).catch((e: Error & { details?: string; shortMessage?: string }) => ({ ok: false, error: e.shortMessage ?? e.details ?? e.message.split('\n')[0] }));
      return { simulated: 'buy 0.01 WETH', steps: steps.map((x) => x.kind), quote, result: out };
    }
    const pool = q(req, 'pool');
    if (pool && /^0x[0-9a-fA-F]{64}$/.test(pool)) {
      const latestB = await client.getBlockNumber();
      const pm = getAddresses(chain.id).poolManager as `0x${string}`;
      const swaps = await client.request({ method: 'eth_getLogs', params: [{ address: pm, topics: ['0x40e9cecb9f5f1f1c5b9c97dec2917b7ee92e57ba5563708daca94dd84ad7112f', pool], fromBlock: `0x${(latestB - 20000n).toString(16)}`, toBlock: `0x${latestB.toString(16)}` }] } as never) as Array<{ transactionHash: string; topics: string[] }>;
      return { count: swaps.length, senders: [...new Set(swaps.map((l) => l.topics[2]))], txs: swaps.slice(-8).map((l) => ({ tx: l.transactionHash, sender: l.topics[2] })) };
    }
    const blocks = BigInt(Math.min(5000, Number(q(req, 'blocks') ?? 500) || 500));
    const which = q(req, 'contract') ?? 'airlock';
    const airlock = ((getAddresses(chain.id) as unknown as Record<string, string>)[which] ?? getAddresses(chain.id).airlock) as `0x${string}`;
    const logs = await client.request({ method: 'eth_getLogs', params: [{ address: airlock, fromBlock: `0x${(latest - blocks).toString(16)}`, toBlock: `0x${latest.toString(16)}` }] } as never) as Array<{ topics: string[]; transactionHash: string; data: string }>;
    return { contract: which, address: airlock, latest: latest.toString(), blocks: blocks.toString(), count: logs.length, sample: logs.slice(0, 3).map((l) => ({ topic0: l.topics[0], topics: l.topics.length, dataLen: l.data.length, tx: l.transactionHash })) };
  });
}
