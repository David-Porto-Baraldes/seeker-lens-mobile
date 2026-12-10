# 📱 Seeker Lens — Native Pocket QR/NFC Token Safety, DEX Liquidity & Push-Alert Guardian for Solana Seeker (`v1.0.0`)

**Native Kotlin + Jetpack Compose Android App (`Seeker Connect 0.2.0` + `Mobile Wallet Adapter 2.1.1`) Turning Live CoinGecko Onchain DEX Data, Exact-Rational ($\mathbb{Q}$) AMM Slippage & 82-Byte Binary SPL Mint Audits Into a Pocket-First "Scan Before You Buy" Experience**

[![License: Apache-2.0](https://img.shields.io/badge/License-Apache_2.0-10b981.svg)](./LICENSE)
[![Installable APK](https://img.shields.io/badge/Android_APK-v1.0.0_Release-14F195?logo=android&logoColor=black)](https://github.com/David-Porto-Baraldes/seeker-lens-mobile/releases/download/v1.0.0/seeker-lens-v1.0.0.apk)
[![Data: Powered by CoinGecko API](https://img.shields.io/badge/Data-Powered_by_CoinGecko_API-8dc63f)](https://www.coingecko.com/en/api)
[![Solana Mobile](https://img.shields.io/badge/Solana_Mobile-Seeker_Connect_%2B_MWA_2.1-9945FF)](https://solanamobile.com)

> **Superteam Earn × CoinGecko `Long Tail` Hackathon (`Seeker Mobile Apps with CoinGecko Data` Track):**
> Scaffolded from Solana Mobile's official **`npx solana-mobile@latest create --template gh:solana-mobile/templates/mobile/kotlin-compose-minimal`** (`Commit #1`: `2bad30a`) and built **100% during the Dec 1 – Dec 15, 2026 hackathon window** under **Apache-2.0**. All market, DEX pool, and OHLCV data are **[Powered by CoinGecko API](https://www.coingecko.com/en/api)** via our zero-key Cloud Run proxy (**`0` API keys shipped in the APK**, verified automatically in CI).
>
> - **🎬 HD 1080p Demo Video (`Android 14 + Official MWA Fake Wallet + Live CoinGecko Pro`):** https://youtu.be/MziHDvlLt6w
> - **📦 Direct Installable Android APK (`v1.0.0`):** https://github.com/David-Porto-Baraldes/seeker-lens-mobile/releases/download/v1.0.0/seeker-lens-v1.0.0.apk
> - **🔐 Live Zero-Key CoinGecko Proxy & Digital Asset Links:** https://seeker-lens-proxy-952479300704.europe-west1.run.app/health
> - **🪪 Verified Android Digital Asset Links (`MWA DappIdentity`):** https://seeker-lens-proxy-952479300704.europe-west1.run.app/.well-known/assetlinks.json

---

## 🎯 Why Seeker Lens Only Makes Sense on a Phone in Your Pocket

Desktop terminals don't sit in your pocket at a Solana conference, merchant counter, meetup sticker wall, or while commuting. **Seeker Lens** combines **four native Android hardware capabilities** with **CoinGecko's deep Solana long-tail DEX coverage** and **Seeker Connect / Mobile Wallet Adapter**:

1. **📷 Live CameraX + Pure-JVM ZXing "Scan Before You Buy" QR Scanner (Zero Play Services Dependency):**
   Point your Solana Seeker camera at any **Solana Pay QR code** (`solana:<recipient>?amount=...&spl-token=<mint>&label=...`), **GeckoTerminal / DEX QR**, or **raw SPL Mint QR**. Before you ever approve a swap, Seeker Lens overlays a plain-language **`0–100` Safety Score**, live CoinGecko DEX pool reserves, 24h hourly sparkline, exact Constant-Product AMM slippage (`$100` / `$500` / `$2,500` clips computed in exact rationals $p/q \in \mathbb{Q}$), and live 82-byte binary `SPL Mint` freeze/mint authority checks.
2. **📳 NFC NDEF Tap-to-Inspect & Tactile Haptic Verdicts (`NfcAdapter` + `VibrationEffect`):**
   Tap any NFC Solana tag or `solana:` link to auto-launch `MainActivity` directly into the live safety HUD, with distinct tactile haptic pulses warning you immediately if **`freezeAuthority` is active on-chain** (honeypot alert!).
3. **🔔 Background `WorkManager` + High-Priority Android Push Notifications (`NotificationCompat`):**
   Arm pocket watch rules on any Solana long-tail token for **price breakouts** OR **DEX pool reserve rug-drops** (`min_reserve_usd`). Even while Seeker rests in your pocket, `PocketWatchWorker` evaluates live CoinGecko Onchain reserves and fires native Android system notifications that deep-link straight back into the affected token!
4. **🔐 Seeker Connect + Mobile Wallet Adapter (`MWA 2.1.1`) + SGT / `$SKR` Hardware Perks:**
   Connects natively to **Seeker Seed Vault**, **Phantom**, **Solflare**, or Solana Mobile's **`Fake Wallet`** (`solana:devnet` default for 1-tap judge testing + instant `solana:mainnet` toggle!) to:
   - Authorize & verify **`DappIdentity`** against our live `/.well-known/assetlinks.json` (`Verification successful`),
   - **Sign-In With Solana (`SIWS`)**,
   - **Cryptographically sign RFC 6962 SHA-256 Token Safety Receipts (`MWA signMessages`)**,
   - **Build & sign wire-format `SPL Memo v2` audit transactions (`MWA signTransactions` & `signAndSendTransactions`)**, and
   - **Detect Token-2022 Seeker Genesis Token (`SGT`) & `$SKR` perks** on the connected wallet, with a ready-to-publish [`publishing/config.yaml`](./publishing/config.yaml) for the **Solana Mobile dApp Store**.

---

## 📸 Native Android Screenshots (Android 14 + Official MWA Fake Wallet + Live CoinGecko Pro)

| 1. Scan-Before-You-Buy HUD & Exact-$\mathbb{Q}$ Slippage | 2. Trending Solana Long-Tail DEX Radar |
| :---: | :---: |
| ![Scan Before You Buy](./docs/01-scan-before-you-buy.png) | ![Trending DEX Radar](./docs/02-trending-dex-radar.png) |

| 3. Background WorkManager & Live Push Alerts | 4. Official MWA Fake Wallet (`Verification successful`) |
| :---: | :---: |
| ![Push Alerts](./docs/03-push-alert-notification.png) | ![MWA Authorize](./docs/04-mwa-fakewallet-authorize.png) |

| 5. Signed Wire-Format `SPL Memo v2` Transaction & RFC 6962 Leaf Proof |
| :---: |
| ![MWA Signed Proof](./docs/05-mwa-signed-receipt-and-memo.png) |

---

## How Coingecko API is used

CoinGecko API is the live long-tail market, DEX pool liquidity, and OHLCV engine of **Seeker Lens** ([`backend/seeker_proxy/service.py`](./backend/seeker_proxy/service.py) & [`app/src/main/java/com/seeker_lens_mobile/data/SeekerProxyClient.kt`](./app/src/main/java/com/seeker_lens_mobile/data/SeekerProxyClient.kt)):

1. **Zero API Keys in the APK (Strict Security Architecture):**
   Anything bundled inside an Android `.apk` can be extracted. **Seeker Lens ships `0` API keys in the Android app** (enforced on every commit by an automated `unzip + grep` binary audit step in [`.github/workflows/android-apk-and-demo.yml`](./.github/workflows/android-apk-and-demo.yml)). All mobile requests route through our stateless Cloud Run proxy (`https://seeker-lens-proxy-952479300704.europe-west1.run.app`), which holds `COINGECKO_PRO_API_KEY` solely in server memory, parses JSON with `parse_float=str` into exact rationals $\mathbb{Q}$, caches bursts for 35 seconds, and automatically falls back to public Onchain v2 if run locally without an API key.
2. **Core CoinGecko Onchain Endpoints Driving Every Screen:**
   - **`GET /onchain/networks/solana/tokens/{mint}`**: Retrieves live USD price (up to 8 decimal places for micro-cap meme tokens), FDV, 24h volume, and aggregate USD reserve depth (`total_reserve_in_usd`).
   - **`GET /onchain/networks/solana/tokens/{mint}/pools`**: Aggregates active `Raydium`, `Orca`, and `Meteora` liquidity pools so Seeker Lens computes exact Constant-Product AMM slippage ($\Delta x / (R_{\text{quote}} + \Delta x)$) and maximum `100-bps` safe pocket swap clips.
   - **`GET /onchain/networks/solana/pools/{pool_address}/ohlcv/hour?limit=24`**: Powers the native Jetpack Compose `Canvas` 24-hour price curve on the Scan HUD.
   - **`GET /onchain/networks/solana/trending_pools`** & **`GET /onchain/search/pools?network=solana`**: Powers the live **Radar** tab and resolves ticker/QR search queries across millions of long-tail Solana tokens.
3. **Clear CoinGecko Attribution Everywhere:**
   Every tab (`Scan`, `Radar`, `Alerts`, `Seeker`) and every Android Push Notification displays **"Data Powered by CoinGecko API"** linking directly to `https://www.coingecko.com/en/api` in compliance with the [CoinGecko Attribution Guide](https://brand.coingecko.com/resources/attribution-guide).

---

## How Solana Mobile is used

Built natively in **Kotlin + Jetpack Compose** directly atop Solana Mobile's official `gh:solana-mobile/templates/mobile/kotlin-compose-minimal` template:

1. **Seeker Connect (`0.2.0`) + Mobile Wallet Adapter (`2.1.1`):**
   - Uses `SeekerConnect`, `MwaSeekerLink`, `SharedPreferencesAuthorizationCache`, `SeekerConnectButton`, and `SeekerConnectDialogs` ([`MainViewModel.kt`](./app/src/main/java/com/seeker_lens_mobile/MainViewModel.kt)).
   - Supports one-tap switching between **`solana:devnet`** (default so judges installing the APK on an emulator with **Solana Mobile Fake Wallet** or Devnet wallets can test immediately with zero SOL balance!) and **`solana:mainnet`**.
   - Verified **`DappIdentity`** backed by live Android Digital Asset Links (`/.well-known/assetlinks.json`).
2. **Cryptographic Signing & Wire-Format `SPL Memo v2` Transactions:**
   - **`signMessages`**: Signs the scanned token's deterministic **RFC 6962 Merkle Leaf Safety Receipt** (`SEEKER-LENS-V1|SYMBOL|MINT|score=...|rfc6962=...`).
   - **`signTransactions` & `signAndSendTransactions`**: Fetches a live `getLatestBlockhash` from Solana RPC, serializes a binary Legacy Transaction invoking **`SPL Memo v2` (`MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr`)** in pure Kotlin ([`SolanaWireCodec.kt`](./app/src/main/java/com/seeker_lens_mobile/domain/SolanaWireCodec.kt)), and signs/broadcasts it through MWA.
   - **`signIn` (`SIWS`)**: Full Sign-In-With-Solana domain & statement proof.
3. **On-Chain 82-Byte Binary `SPL Mint` Audit, Top-10 Holders & Seeker Genesis Token (`SGT` / `$SKR`):**
   - Decodes raw 82-byte `SPL Mint` & `Token-2022` account headers (`getAccountInfo`) plus `getTokenLargestAccounts` to flag active `freezeAuthority` honeypots and whale concentration before you buy.
   - Inspects connected wallet `SPL` & `Token-2022` accounts (`nonTransferable` NFT extension check) for **Seeker Genesis Token (SGT)** & **`$SKR`** Guardian perks, paired with a dApp Store [`publishing/config.yaml`](./publishing/config.yaml).

---

## 🚀 Setup & Build Instructions

### 1. Install the Pre-Built Signed APK Directly (Fastest for Judges)
Download [`seeker-lens-v1.0.0.apk`](https://github.com/David-Porto-Baraldes/seeker-lens-mobile/releases/download/v1.0.0/seeker-lens-v1.0.0.apk) onto your **Solana Seeker**, Android phone, or Android 14+ Emulator (with Phantom, Solflare, or Solana Mobile's [Fake Wallet](https://github.com/solana-mobile/mobile-wallet-adapter/releases/download/v2.2.1/fakewallet-v1-debug.apk) installed):
```bash
adb install -r seeker-lens-v1.0.0.apk
```

### 2. Build the Native Android App from Source
Requires **JDK 21** and **Android SDK (`compileSdk 37`)**:
```bash
git clone https://github.com/David-Porto-Baraldes/seeker-lens-mobile.git
cd seeker-lens-mobile

# Run Kotlin JUnit unit test suite (ExactRational Q math, Solana Pay QR parser, 82-byte SPL Mint & Memo wire codec)
./gradlew testDebugUnitTest

# Build installable Debug & Release APKs (falls back automatically to debug signing if custom keystore env is unset)
./gradlew assembleDebug assembleRelease
```

### 3. Run the Zero-Key CoinGecko Proxy Locally (Optional — Live Cloud Run Proxy Already Active)
```bash
cp .env.example .env
# Optional: set COINGECKO_PRO_API_KEY in .env (automatically falls back to public Onchain v2 if left blank)

python3 -m venv .venv
source .venv/bin/activate
pip install -r backend/requirements.txt pytest

# Run backend unit & Digital Asset Links contract tests
PYTHONPATH=backend pytest backend/tests/test_seeker_proxy.py -v

# Start proxy on http://127.0.0.1:8080
PYTHONPATH=backend uvicorn seeker_proxy.app:app --host 127.0.0.1 --port 8080
```

---

## 📜 Attribution & License

- **Market, DEX Pool & OHLCV Data Powered by [CoinGecko API](https://www.coingecko.com/en/api)**.
- All safety scores, Constant-Product AMM slippage models in $\mathbb{Q}$, and binary SPL Mint authority checks are deterministic informational analytics by **Seeker Lens** and do not constitute financial advice.
- Open-sourced under the **Apache License 2.0** ([`LICENSE`](./LICENSE)).
