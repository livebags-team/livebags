import type { VercelRequest, VercelResponse } from '@vercel/node';
import { cors, q } from './_lib.js';

// Token logos, served from LiveBags' own address so they load in every browser.
// Doppler logos live on IPFS; public gateways are slow or blocked in some places,
// so this races a few, shrinks the picture to a small square and caches it hard.
const GATEWAYS = ['https://ipfs.filebase.io/ipfs/', 'https://magic.decentralized-content.com/ipfs/', 'https://4everland.io/ipfs/', 'https://ipfs.io/ipfs/'];
const OTHER_HOSTS = ['assets.geckoterminal.com', 'coin-images.coingecko.com'];
const MAX_BYTES = 12 * 1024 * 1024;

function sources(u: string): string[] {
  if (u.startsWith('ipfs://')) return GATEWAYS.map((g) => g + u.slice(7).replace(/^ipfs\//, ''));
  let url: URL;
  try { url = new URL(u); } catch { return []; }
  if (url.protocol !== 'https:') return [];
  const m = url.pathname.match(/^\/ipfs\/([A-Za-z0-9]{40,100}(?:\/[^?#]*)?)$/);
  if (m) return GATEWAYS.map((g) => g + m[1]);
  return OTHER_HOSTS.includes(url.hostname) ? [url.toString()] : [];
}

async function fetchImage(src: string): Promise<{ body: Buffer; type: string }> {
  const r = await fetch(src, { signal: AbortSignal.timeout(8000), redirect: 'follow' });
  if (!r.ok) throw new Error(String(r.status));
  const type = r.headers.get('content-type') ?? '';
  if (!type.startsWith('image/')) throw new Error('not an image');
  const len = Number(r.headers.get('content-length') ?? 0);
  if (len > MAX_BYTES) throw new Error('too large');
  const body = Buffer.from(await r.arrayBuffer());
  if (body.length > MAX_BYTES) throw new Error('too large');
  return { body, type };
}

export default async function handler(req: VercelRequest, res: VercelResponse) {
  if (cors(req, res)) return;
  const u = q(req, 'u') ?? '';
  const list = sources(u);
  if (!list.length) { res.status(400).json({ error: 'Only IPFS or GeckoTerminal token logos' }); return; }
  try {
    const img = await Promise.any(list.map(fetchImage));
    let out = img.body, type = img.type;
    if (type !== 'image/svg+xml' && type !== 'image/gif') {
      try {
        const sharp = (await import('sharp')).default;
        out = await sharp(img.body, { failOn: 'none' }).rotate().resize(256, 256, { fit: 'cover' }).webp({ quality: 82 }).toBuffer();
        type = 'image/webp';
      } catch { /* send the original if it can't be resized */ }
    }
    res.setHeader('content-type', type);
    res.setHeader('cache-control', 'public, max-age=86400, s-maxage=2592000, immutable');
    if (type === 'image/svg+xml') res.setHeader('content-security-policy', "default-src 'none'; style-src 'unsafe-inline'");
    res.status(200).send(out);
  } catch {
    res.status(404).json({ error: 'Logo not found' });
  }
}
