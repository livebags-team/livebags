// Vercel / serverless entry: the default export is the Hono app.
import { configFromEnv, createApp } from "./proxy";

const app = createApp(configFromEnv(process.env));
export default app;
