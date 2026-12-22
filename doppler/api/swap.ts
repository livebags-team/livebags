import type { VercelRequest, VercelResponse } from '@vercel/node';
import { buildSwap } from '../core/evm.js';
import { bigintParam, cors, isAddress, run, slippage } from './_lib.js';

// POST /api/swap { chain, address, side, amount, wallet, slippageBps }
// Returns unsigned wallet transactions (approvals if needed, then the Doppler pool swap).
// Nothing is signed or sent here: the user's own wallet signs every step.
export default async function handler(req: VercelRequest, res: VercelResponse) {
  if (cors(req, res)) return;
  await run(res, async () => {
    if (req.method !== 'POST') throw new Error('POST only');
    const b = (typeof req.body === 'string' ? JSON.parse(req.body) : req.body) ?? {};
    if (!isAddress(b.address)) throw new Error('address must be a 0x token address');
    if (!isAddress(b.wallet)) throw new Error('wallet must be a 0x address');
    const side = b.side === 'buy' ? 'buy' : 'sell';
    return buildSwap(String(b.chain ?? 'base'), b.address, side, bigintParam(String(b.amount ?? ''), 'amount'), b.wallet, slippage(b.slippageBps));
  });
}
