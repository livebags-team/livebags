import type { VercelRequest, VercelResponse } from '@vercel/node';
import { balanceOf } from '../core/evm.js';
import { cors, isAddress, q, run } from './_lib.js';

// GET /api/balance?chain=base&token=0x…&wallet=0x… — how much of a token a wallet holds (for wallet bags).
export default async function handler(req: VercelRequest, res: VercelResponse) {
  if (cors(req, res)) return;
  const token = q(req, 'token'), wallet = q(req, 'wallet');
  await run(res, async () => {
    if (!isAddress(token) || !isAddress(wallet)) throw new Error('token and wallet must be 0x addresses');
    return { balance: (await balanceOf(q(req, 'chain') ?? 'base', token, wallet)).toString() };
  });
}
