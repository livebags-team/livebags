<p align="center"><img src="docs/brand/wordmark.png" width="420" alt="livebags"></p>

# LiveBags

**Your open Solana trades, live in your status bar.** LiveBags is a native Android app for the Solana Seeker. Pin a position ("bag") and it becomes an Android 16 **Live Update**: the PnL sits in a status-bar chip, and the lock screen shows a bar running from your stop-loss through your entry to your take-profit, with the live price moving along it. Prices come from the CoinGecko API.

Built for the **Long Tail hackathon** (CoinGecko API × Superteam), *Seeker Mobile Apps* track. All code in this repository was written from 10 Dec 2026 onwards, starting from Solana Mobile's official `kotlin-compose-minimal` template.

> 🚧 Work in progress. Install steps, the judge quick test, the demo video and screenshots are added as the build lands.

## Why it only makes sense on a phone

- **Live Updates (Android 16).** Android's version of iPhone Live Activities: an ongoing, promoted notification with a status-bar chip, top-of-shade placement and a lock-screen card. LiveBags uses `Notification.ProgressStyle` with a red stop-loss segment, a green take-profit segment, an entry marker and a tracker at the live price.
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
