# LiveBags — Long Tail submission (Seeker Mobile Apps track)

Paste-ready text for the Superteam Earn submission form.

- **GitHub repo:** https://github.com/livebags-team/livebags
- **APK / live link:** https://livebags-proxy.vercel.app/v1/app/apk (direct download of the latest CI build; also on https://github.com/livebags-team/livebags/releases)
- **Demo video (≤3 min):** https://x.com/livebagsx/status/2132979098360381653

---

## One-liner

LiveBags turns an open Solana trade into a live lock-screen card you can close with one tap — take profit without ever opening the app.

## What it is

Pin a position (a "bag") and it becomes a **Live Update**: a rich card on your Seeker's lock screen showing the token, live PnL, a sparkline, and a stop-loss → entry → take-profit bar with the price moving along it. When you're ready, tap the bag right on the lock screen; your wallet approves the sale in Seed Vault and the profit is bagged. The LiveBags app never opens.

## Why it only makes sense on a phone

- **Lock-screen trading.** The Live Update is a control, not a readout. Tapping it runs zip-to-sell over the lock screen — the whole point is that a browser tab can't live on your lock screen or sign with Seed Vault.
- **Feel your bags.** A haptic pulse every time a bag crosses a step you set (default +10%). Feel the market move without looking.
- **Desk mode.** A charging-dock market display built on Android's screen-saver service.
- **Built for Seeker.** One-tap Connect with Seeker, Sign-In with Solana, a Seeker Genesis Token check, and 5 live bags for Genesis owners.

## How CoinGecko API is used (core)

Every price, chart, token-safety fact, and wallet cost-basis figure comes from the CoinGecko API, through a proxy that keeps the key out of the APK. Live price for each bag, token pages (liquidity, pools, GT score, holders), OHLCV charts, search, trending, and wallet holdings/PnL. Credited "Data by CoinGecko API" on every surface, including the Live Update header. (Full route→endpoint table in the README.)

## How Solana Mobile is used (core)

- **Seeker Connect / Mobile Wallet Adapter** for one-tap connect and **Sign-In with Solana** (verifies the wallet with no funds — judges can run the full connect-and-sign flow on the Fake Wallet).
- **Zip-to-sell** builds a Jupiter swap and signs & sends it through the wallet (Seed Vault on a Seeker), straight from the Live Update, over the lock screen.
- **Wallet bags** read the connected wallet's holdings and average cost basis for a true entry price and PnL.
- **Seeker Genesis Token** check unlocks 5 live bags for Genesis owners.

## How judges can test it (no funds needed)

1. Install the APK from the latest release (it talks to the hosted proxy — no setup).
2. **Paper bag path (no wallet):** search a token, open a $100 paper bag, pin it, and it appears on your lock screen. Tap **Close bag** twice to zip it shut and see the result card. This exercises the whole pin → Live Update → close loop with no wallet.
3. **Wallet path:** tap **Connect with Seeker** → it runs Sign-In with Solana (works on a Seeker or any Android device with the Fake Wallet). A real zip-to-sell needs a funded wallet (it's a live Jupiter swap).

## Built during the hackathon

New project. All code written from 10 Dec 2026, scaffolded from Solana Mobile's official `kotlin-compose-minimal` template. Requirements met: native Android (Kotlin/Compose), working MWA/Seeker Connect wallet flow, CoinGecko at the core, API key kept out of the APK (served by a proxy), deployed against mainnet.
