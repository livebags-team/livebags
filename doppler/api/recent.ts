import type { VercelRequest, VercelResponse } from '@vercel/node';
import { recentLaunches } from '../core/evm.js';
import { cors, q, run } from './_lib.js';

// GET /api/recent?chain=base&limit=12 — tokens just launched through Doppler's Airlock.
export default async function handler(req: VercelRequest, res: VercelResponse) {
  if (cors(req, res)) return;
  await run(res, async () => recentLaunches(q(req, 'chain') ?? 'base', Math.max(1, Math.min(30, Number(q(req, 'limit') ?? 12) || 12))), 30);
}
