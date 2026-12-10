// Vercel entry point: every path is rewritten here (see vercel.json).
import { handle } from "hono/vercel";
import { configFromEnv, createApp } from "../src/app.ts";

export const config = { runtime: "nodejs" };

const app = createApp(configFromEnv(process.env));
export default handle(app);
