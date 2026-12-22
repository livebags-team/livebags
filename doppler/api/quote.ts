import type { VercelRequest, VercelResponse } from '@vercel/node';
import { quote } from '../core/evm.js';
import { bigintParam, cors, isAddress, q, run, slippage } from './_lib.js';

// GET /api/quote?chain=base&address=0x…&side=sell&amount=<base units>&slippageBps=300
export default async function handler(req: VercelRequest, res: VercelResponse) {
  if (cors(req, res)) return;
  const address = q(req, 'address');
  await run(res, async () => {
    if (!isAddress(address)) throw new Error('address must be a 0x token address');
    const side = q(req, 'side') === 'buy' ? 'buy' : 'sell';
    return quote(q(req, 'chain') ?? 'base', address, side, bigintParam(q(req, 'amount'), 'amount'), slippage(q(req, 'slippageBps')));
  });
}
