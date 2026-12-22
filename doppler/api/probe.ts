import type { VercelRequest, VercelResponse } from '@vercel/node';
import { getAddresses } from '@whetstone-research/doppler-sdk/evm';
import { clientFor } from '../core/evm.js';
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
