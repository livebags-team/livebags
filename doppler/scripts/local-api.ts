// Runs the API's Vercel functions on a plain Node server (CI's Android emulator reaches it at
// http://10.0.2.2:8788). Same handlers as production; only the req/res shim is local.
//   npx tsx scripts/local-api.ts
import { createServer, type IncomingMessage, type ServerResponse } from 'node:http';
import { readdirSync } from 'node:fs';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { dirname, join } from 'node:path';

const apiDir = join(dirname(fileURLToPath(import.meta.url)), '..', 'api');
const routes = new Map<string, (req: unknown, res: unknown) => unknown>();
for (const f of readdirSync(apiDir)) {
  if (!f.endsWith('.ts') || f.startsWith('_')) continue;
  const mod = await import(pathToFileURL(join(apiDir, f)).href);
  routes.set(f.replace(/\.ts$/, ''), mod.default);
}

function shim(req: IncomingMessage, res: ServerResponse, url: URL, body: string) {
  const query: Record<string, string> = {};
  url.searchParams.forEach((v, k) => { query[k] = v; });
  const vreq = Object.assign(req, { query, body: body ? (() => { try { return JSON.parse(body); } catch { return body; } })() : undefined });
  const vres = Object.assign(res, {
    status(code: number) { res.statusCode = code; return vres; },
    json(obj: unknown) { res.setHeader('content-type', 'application/json'); res.end(JSON.stringify(obj)); return vres; },
    send(b: unknown) { res.end(b as never); return vres; },
  });
  return [vreq, vres] as const;
}

const port = Number(process.env.PORT ?? 8788);
createServer(async (req, res) => {
  const url = new URL(req.url ?? '/', 'http://local');
  const name = url.pathname.replace(/^\/api\//, '').replace(/\/$/, '');
  const handler = routes.get(name);
  if (!handler) { res.statusCode = 404; res.end('{"error":"not found"}'); return; }
  const chunks: Buffer[] = [];
  for await (const c of req) chunks.push(c as Buffer);
  const [vreq, vres] = shim(req, res, url, Buffer.concat(chunks).toString('utf8'));
  try { await handler(vreq, vres); } catch (e) { res.statusCode = 500; res.end(JSON.stringify({ error: String(e) })); }
}).listen(port, () => console.log(`LiveBags API on http://127.0.0.1:${port} (${[...routes.keys()].join(', ')})`));
