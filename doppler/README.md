# LiveBags for Doppler

Your Doppler bags, live on every screen. Every price and every trade goes through the token's own
[Doppler](https://docs.doppler.lol) pool, never an aggregator. iPhone, Android and desktop get the same app.

Three pieces share one core:

| Piece | What it is | Where |
|---|---|---|
| **LiveBags for Doppler** | Installable web app (PWA) for iPhone, Android and desktop. Pin a Doppler token as a bag, watch live PnL with Bagsy, get buzzed at every step and at your take-profit / stop-loss, hold to zip & sell through the Doppler pool. | `web/` |
| **Drop-in kit** | React components any Doppler app (Doppler's own app, Zora, Bankr…) can add: `LiveBagCard`, `PinBagButton`, `HoldToZip`, `LaunchWatch`, `Bagsy`, hooks. Or embed with an iframe: `/embed?chain=base&address=0x…`. | `kit/` |
| **Launch watch** | For creators: market cap, how far along the Doppler curve the launch is, and every buy and sell in its pool. | `/launch` in the app, `LaunchWatch` in the kit |

## How it uses Doppler

- **Pool lookup:** `Airlock.getAssetData(token)` finds the pool initializer, then `doppler-sdk` reads the
  multicurve pool (`getMulticurvePool().getState()`) or the dynamic auction hook.
- **Prices:** `sdk.quoter.quoteExactInputV4` on the token's own v4 pool: the price is what one token sells for right now.
- **Trades:** a single v4 swap through Doppler's Universal Router (`getAddresses(chain).universalRouter`), UR 2.0
  structs (2.1.1 on Robinhood Chain), with Permit2 approvals when the input is an ERC-20. Encoding is checked
  byte-for-byte against Uniswap's `V4Planner`. The API only builds unsigned transactions; the user's wallet signs.
- **Launch watch:** the pool's far tick gives the end-of-curve market cap; PoolManager `Swap` events filtered by
  pool id give recent buys and sells.
- **Dollars:** only the numeraire (ETH/WETH) is turned into USD, with CoinGecko (`COINGECKO_API_KEY`, same key as the LiveBags proxy).

## API (Vercel functions in `api/`)

```
GET  /api/token?chain=base&address=0x…
GET  /api/quote?chain=base&address=0x…&side=sell&amount=<base units>&slippageBps=300
POST /api/swap   { chain, address, side, amount, wallet, slippageBps } -> { quote, steps[] }
GET  /api/launch?chain=base&address=0x…&minutes=60
GET  /api/balance?chain=base&token=0x…&wallet=0x…
GET  /api/health
```

Chains: Base (default), Ink, Unichain, Arbitrum, Ethereum; Robinhood Chain when `ROBINHOOD_RPC_URL` is set.
Set `BASE_RPC_URL` (etc.) to use a private RPC instead of the public one.

## Using the kit in a Doppler app

```tsx
import { setApiBase, PinBagButton, LiveBagCard, useDopplerToken } from 'livebags-doppler/kit';
import 'livebags-doppler/kit/kit.css';

setApiBase('https://<livebags-doppler deployment>');
<PinBagButton chain="base" address={token} wallet={account} appUrl="https://<livebags-doppler deployment>" />
```

Or with no code: `<iframe src="https://<deployment>/embed?chain=base&address=0x…" width="380" height="170"></iframe>`.

## Develop

```sh
cd doppler
npm install
npm test          # bag math + router encoding
npm run build     # typecheck + web build
```

Deploy: Vercel project with root directory `doppler/` (framework Vite, functions in `api/`).
