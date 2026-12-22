import type { VercelRequest, VercelResponse } from '@vercel/node';
import { getTokenState } from '../core/evm.js';
import { cors, isAddress, q, run } from './_lib.js';

// GET /api/token?chain=base&address=0x… — price and pool facts, straight from the token's Doppler pool.
export default async function handler(req: VercelRequest, res: VercelResponse) {
  if (cors(req, res)) return;
  const address = q(req, 'address');
  await run(res, async () => {
    if (!isAddress(address)) throw new Error('address must be a 0x token address');
    return getTokenState(q(req, 'chain') ?? 'base', address);
  }, 5);
}
