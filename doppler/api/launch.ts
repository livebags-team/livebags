import type { VercelRequest, VercelResponse } from '@vercel/node';
import { getLaunch } from '../core/evm.js';
import { cors, isAddress, q, run } from './_lib.js';

// GET /api/launch?chain=base&address=0x…&minutes=60 — launch watch for creators.
export default async function handler(req: VercelRequest, res: VercelResponse) {
  if (cors(req, res)) return;
  const address = q(req, 'address');
  await run(res, async () => {
    if (!isAddress(address)) throw new Error('address must be a 0x token address');
    const minutes = Math.max(5, Math.min(240, Number(q(req, 'minutes') ?? 60) || 60));
    return getLaunch(q(req, 'chain') ?? 'base', address, minutes);
  }, 10);
}
