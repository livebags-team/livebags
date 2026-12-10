import { readFileSync, existsSync } from "node:fs";
import { serve } from "@hono/node-server";
import { configFromEnv, createApp } from "./proxy.js";

// Minimal .env loader so the key is read in-process and never printed.
function loadDotEnv(path: string) {
  if (!existsSync(path)) return;
  for (const line of readFileSync(path, "utf8").split(/\r?\n/)) {
    const m = line.match(/^\s*([A-Z0-9_]+)\s*=\s*(.*)\s*$/);
    if (!m || line.trim().startsWith("#")) continue;
    if (process.env[m[1]] === undefined) process.env[m[1]] = m[2].replace(/^['"]|['"]$/g, "");
  }
}

loadDotEnv(new URL("../.env", import.meta.url).pathname);
const config = configFromEnv(process.env);
const port = Number(process.env.PORT ?? 8787);

const api = createApp(config);
// Local runs log each request (method, path without query, status, time) for debugging; no secrets.
const logged = async (req: Request) => {
  const t = Date.now();
  const res = await api.fetch(req);
  console.log(`${req.method} ${new URL(req.url).pathname} -> ${res.status} ${Date.now() - t}ms`);
  return res;
};

serve({ fetch: logged, port, hostname: "0.0.0.0" }, () => {
  console.log(`LiveBags proxy on :${port} (plan=${config.plan}, key ${config.apiKey ? "configured" : "MISSING"})`);
});
