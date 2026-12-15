<p align="center"><img src="docs/brand/wordmark.png" width="420" alt="LiveBags"></p>

# LiveBags

**Your open Solana trades, live on your lock screen.** LiveBags is a native Android app for the Solana Seeker. Pin a position (a "bag") and it becomes a **Live Update**: a rich card on your lock screen and at the top of the notification shade showing the token, live PnL, a sparkline and a bar running from your stop-loss through your entry to your take-profit, with the live price moving along it. Prices come from the **CoinGecko API**.

**Secure the bag without opening the app.** When the pump hits, tap the bag on its Live Update — right from the lock screen. LiveBags zips it shut, your wallet approves the sale, and the profit is bagged. The LiveBags app never opens.

**▶ Demo video:** https://x.com/livebagsx/status/2132967750326775881 · **📲 Install the APK:** https://livebags-proxy.vercel.app/v1/app/apk

Built for the **Long Tail hackathon** (CoinGecko API × Superteam), *Seeker Mobile Apps* track. All code in this repository was written from **10 Dec 2026** onwards, scaffolded from Solana Mobile's official `kotlin-compose-minimal` template.

## Screenshots

| Lock screen | Notification shade | Bag closed | Desk mode |
|---|---|---|---|
| <img src="docs/screenshots/01-lock-screen.png" width="200"> | <img src="docs/screenshots/02-notification-shade.png" width="200"> | <img src="docs/screenshots/03-profit-bagged.png" width="200"> | <img src="docs/screenshots/04-desk-mode.png" width="320"> |

*(Captured on the Android 16 CI emulator.)* The product-film source (HTML scenes, synthesized soundtrack, render scripts) is in `docs/demo-film/`; the demo video is at https://x.com/livebagsx/status/2132967750326775881.

## Secure the bag without opening the app

Most trading apps only *show* your trade in a notification. To close it you still unlock, open the app, find the position and tap through. With LiveBags you act where you're already looking — in a meeting, on the road, mid-scroll.

**A wallet bag (real tokens):**
1. On the lock screen, tap **Bagsy** on the Live Update (or the **Close bag** action). He zips halfway and the phone buzzes.
2. Your wallet's approval slides up. On a Seeker that's **Seed Vault**: double-tap the side button, thumb on the sensor. No LiveBags screen opens — only your wallet's own approval.
3. The card reads *Signed · confirming on Solana*, Bagsy zips shut, and a **Profit bagged** card shows your result and the SOL you received. You're still on the lock screen.

The sale is a real Jupiter swap, signed in your wallet. Nothing is sold without your approval — that step is the wallet's, and it can't be skipped.

**A paper bag (practice, no wallet, no funds):** tap **Close bag** twice (or once, if you choose) and the bag closes at the live price. Two taps is the default, so a pocket tap can't close a trade; switch to **One tap · faster** on the Home screen if you prefer.

## Why it only makes sense on a phone

- **Live Updates.** An ongoing, promoted notification that lives on the lock screen, at the top of the shade and on the always-on display — the same rich LiveBags card on every Android version. It shows the token logo, live PnL, a sparkline, and a stop-loss → entry → take-profit bar with a tracker at the live price.
- **Close from the lock screen.** The Live Update is a control, not just a display. Tapping Bagsy runs zip-to-sell over the lock screen, so you take profit without opening the app.
- **Feel your bags.** A haptic pulse every time a bag crosses a step you set (default **+10%**; pick 5 / 10 / 25 / 50% or a custom step). Feel the market move without looking.
- **Desk mode.** A charging-dock market display built on Android's screen-saver service — your bags as a glanceable dashboard while the phone charges.
- **Built for Seeker.** Seeker Connect for one-tap wallet connection, a Seeker Genesis Token check, and **5 live bags for Genesis owners** (3 otherwise).

## How CoinGecko API is used

The app never holds the API key. It talks to a small proxy (`proxy/`) that calls CoinGecko and returns trimmed, normalized JSON. Data is credited **"Data by CoinGecko API"** on the Live Update, the result card and every screen that shows it. PnL, targets and progress are computed by LiveBags and labelled as such.

| App feature | Proxy route | CoinGecko endpoint |
|---|---|---|
| Live price for every pinned bag (one batched call every 15 s) | `GET /v1/prices` | `/onchain/simple/networks/solana/token_price/{addresses}` |
| Token page: price, liquidity, volume, top pool | `GET /v1/token/:address` | `/onchain/networks/solana/tokens/{address}?include=top_pools` |
| Safety facts: GT Score, mint / freeze authority, top-10 holders | `GET /v1/token/:address` | `/onchain/networks/solana/tokens/{address}/info` |
| Price chart with entry / TP / SL guides | `GET /v1/ohlcv/:pool` | `/onchain/networks/solana/pools/{pool}/ohlcv/{timeframe}` |
| Token / pool search | `GET /v1/search` | `/onchain/search/pools` |
| Trending tokens | `GET /v1/trending` | `/onchain/networks/solana/trending_pools` |
| "Track my wallet": holdings | `GET /v1/wallet/:address/holdings` | `/onchain/wallets/{address}/balances` |
| Real entry price for wallet bags (average buy price) | `GET /v1/wallet/:address/pnl` | `/onchain/wallets/{address}/pnl` |

The proxy also serves the swap quote and transaction used by zip-to-sell (`GET /v1/swap/quote`, `POST /v1/swap/tx`, via Jupiter), on-chain balance and transaction-delta reads for recording real fills, and the Seeker Genesis Token lookup.

## How Solana Mobile is used

- **Seeker Connect / Mobile Wallet Adapter** (`com.solanamobile:seeker-connect`) for one-tap "Connect with Seeker" and wallet authorization.
- **Zip-to-sell** builds a Jupiter swap and signs & sends it through the wallet (**Seed Vault** on a Seeker), straight from the Live Update — over the lock screen, via a `showWhenLocked` activity that hosts only the wallet approval.
- **Wallet bags** read the connected wallet's Solana holdings and average cost basis for a true entry price and PnL.
- **Seeker Genesis Token** check unlocks 5 live bags for Genesis owners; the badge shows the Genesis number.

## Repository layout

```
android/   Native Android app (Kotlin, Jetpack Compose, Seeker Connect)
proxy/     CoinGecko proxy (TypeScript, Hono) — holds the API key, deploys to Vercel or runs with Node
ci/        Emulator demo script used by GitHub Actions
docs/      Brand assets and the demo-film source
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

The latest debug APK downloads directly from https://livebags-proxy.vercel.app/v1/app/apk (always the newest CI build) and is also attached to the newest [GitHub release](../../releases) — install it on any Android 8+ device (Live Updates are best on Android 16 / Seeker).

## Judge quick test (no funds needed)

1. Install the APK from the latest release. It talks to the hosted proxy, so no setup is required.
2. **Paper bag path (no wallet, no funds):** search a token (e.g. BONK), open a **$100 paper bag**, and pin it. The Live Update appears on your lock screen. Tap **Close bag** twice to zip it shut and see the result card. This exercises the whole pin → Live Update → close loop with no wallet.
3. **Wallet path:** tap **Connect with Seeker** and approve. On a Seeker, or any Android device with the [Fake Wallet](https://docs.solanamobile.com/android-native/fake-wallet), the connect + sign flow runs through Mobile Wallet Adapter. A real zip-to-sell needs a funded wallet (it's a live Jupiter swap).

## Continuous integration

Every push builds the APK, runs unit tests for the proxy and the app, deploys the proxy, then boots Android 16 and Android 14 emulators, opens and pins a bag, and captures screenshots of the Live Update (lock screen, shade, zip states, result card). A real tap on Bagsy is driven in the emulator to verify the close flow. Results are attached to each run as artifacts.
