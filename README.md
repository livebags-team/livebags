<p align="center"><img src="docs/brand/wordmark.png" width="420" alt="livebags"></p>

# LiveBags

**Your open Solana trades, live in your status bar.** LiveBags is a native Android app for the Solana Seeker. Pin a position ("bag") and it becomes an Android 16 **Live Update**: the PnL sits in a status-bar chip, and the lock screen shows a bar running from your stop-loss through your entry to your take-profit, with the live price moving along it. Prices come from the CoinGecko API.

**Close the trade right from the notification, no app needed.** Busy when the pump hits? Pull down the shade, tap the bag on its Live Update, and LiveBags zips it shut and secures your profit without you ever opening the app.

Built for the **Long Tail hackathon** (CoinGecko API × Superteam), *Seeker Mobile Apps* track. All code in this repository was written from 10 Dec 2026 onwards, starting from Solana Mobile's official `kotlin-compose-minimal` template.

> 🚧 Work in progress. Install steps, the judge quick test, the demo video and screenshots are added as the build lands.

## Secure the bag without opening the app

Most trading apps only *show* your trade in a notification. To close it you still unlock, open the app, find the position and tap through. With LiveBags you act right where you're already looking: in a meeting, on the road or mid-scroll, securing a bag takes two taps on the notification.

1. **Pull down the shade.** Your bag is the Live Update at the top.
2. **Tap Close bag** (on Android 15 and older, you can also tap Bagsy). The bag zips halfway, you feel a short buzz, and the button now reads *Tap again to close*.
3. **Tap again within 6 seconds.** The bag zips shut with a firm buzz and LiveBags closes it at the live price. A **Bag secured** card shows your result (**Bag closed** if it was a loss).

Two taps is the default, so a stray tap in your pocket can't close a trade. If you'd rather be quicker, switch **Close from the Live Update** to **One tap · faster** on the Home screen.

Paper bags close completely from the notification. A wallet bag's tap jumps straight to its sell review, because your Seeker wallet has to sign the sale.

## Why it only makes sense on a phone

- **Live Updates (Android 16).** Android's version of iPhone Live Activities: an ongoing, promoted notification with a status-bar chip, top-of-shade placement and a lock-screen card. LiveBags uses `Notification.ProgressStyle` with a red stop-loss segment, a green take-profit segment, an entry marker and a tracker at the live price.
- **Close from the notification.** The Live Update is a control, not just a display. Tap Close bag twice (or once, if you choose) and the trade is closed and the profit secured without opening the app, with a zipper buzz on each tap so you feel it happen.
- *(next)* **Haptic ticker:** feel your bag move without looking at the screen.
- *(next)* **Desk mode:** a charging-dock market display built on Android's screen-saver service.

## How CoinGecko API is used

The app never holds the API key. It talks to a small proxy (`proxy/`) that calls CoinGecko and returns trimmed, normalized JSON.

| App feature | Proxy route | CoinGecko endpoint |
|---|---|---|
| Live price for every pinned bag (one batched call every 15 s) | `GET /v1/prices` | `/onchain/simple/networks/solana/token_price/{addresses}` |
| Token page: price, liquidity, volume, top pool | `GET /v1/token/:address` | `/onchain/networks/solana/tokens/{address}?include=top_pools` |
| Safety facts: GT Score, mint / freeze authority, top-10 holders | `GET /v1/token/:address` | `/onchain/networks/solana/tokens/{address}/info` |
| Price chart with entry / TP / SL guides | `GET /v1/ohlcv/:pool` | `/onchain/networks/solana/pools/{pool}/ohlcv/{timeframe}` |
| Token search | `GET /v1/search` | `/onchain/search/pools` |
| "Track my wallet": holdings | `GET /v1/wallet/:address/holdings` | `/onchain/wallets/{address}/balances` |
| Real entry price for wallet bags (average buy price) | `GET /v1/wallet/:address/pnl` | `/onchain/wallets/{address}/pnl` |

Data is credited as "Data by CoinGecko API" wherever it appears. PnL, targets and progress are calculated by LiveBags and labelled as such.

## How Solana Mobile is used

- **Seeker Connect / Mobile Wallet Adapter** (`com.solanamobile:seeker-connect`) for "Connect with Seeker" and wallet authorization.
- **Wallet bags** read the connected wallet's Solana holdings and cost basis.
- *(next)* Opening and closing positions with Jupiter swaps signed in the Seeker wallet, Seeker Genesis Token check, SKR support.

## Repository layout

```
android/   Native Android app (Kotlin, Jetpack Compose, Seeker Connect)
proxy/     CoinGecko proxy (TypeScript, Hono) — holds the API key, deploys to Vercel or runs with Node
ci/        Emulator demo script used by GitHub Actions
```

## Setup

**Proxy**

```sh
cd proxy
cp .env.example .env    # put your CoinGecko key in .env (never commit it)
npm install
npm test
npm start               # http://localhost:8787
```

**App**

```sh
cd android
./gradlew :app:assembleDebug                                   # emulator build, talks to http://10.0.2.2:8787
./gradlew :app:assembleDebug -Plivebags.proxyUrl=https://…     # point it at a deployed proxy
```

## Continuous integration

Every push builds the APK, runs unit tests for the proxy and the app, then boots an Android 16 emulator, opens a paper bag on BONK, pins it and captures screenshots of the Live Update (status bar, notification shade, lock screen). Results are attached to each run as artifacts.
