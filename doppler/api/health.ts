import type { VercelRequest, VercelResponse } from '@vercel/node';
import { CHAIN_LIST } from '../core/chains.js';
import { cors } from './_lib.js';

export default function handler(req: VercelRequest, res: VercelResponse) {
  if (cors(req, res)) return;
  res.status(200).json({
    ok: true, service: 'livebags-doppler',
    chains: CHAIN_LIST.map((c) => ({ key: c.key, name: c.name, enabled: Boolean(process.env[c.rpcEnv] || c.defaultRpc) })),
    usdConversion: process.env.COINGECKO_API_KEY ? 'coingecko-key' : 'coingecko-public',
  });
}
