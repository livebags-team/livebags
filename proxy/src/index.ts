// Vercel entry: the default export is a Hono app (Vercel's Hono preset looks for this file).
import { Hono } from "hono";
import { configFromEnv, createApp } from "./proxy.js";

const app = new Hono();
app.route("/", createApp(configFromEnv(process.env)));

export default app;
