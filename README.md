# ResQMesh

Offline peer-to-peer SOS mesh relay built in **24 hours at CodeVerse 2.0 (VIT Bhopal University)**.

ResQMesh lets nearby Android devices discover each other and relay emergency SOS messages over **Google Nearby Connections** (BLE / Wi-Fi) when cellular networks and internet access are unavailable. It also includes an optional **React + Supabase** responder dashboard and backend for gateway devices that regain connectivity.

## What's Inside

- **`app/`** — Android app (Kotlin, Jetpack Compose, Material 3, Room, WorkManager, Google Nearby Connections API, plus a Bluetooth RFCOMM fallback transport).
- **`dashboard/`** — Web Emergency Command Center (React, TypeScript, Vite, Tailwind CSS, Leaflet, Supabase). Includes a zero-config **Demo/Mock mode** and an optional **Supabase live mode**.
- **`backend/`** — Supabase PostgreSQL migrations and Edge Functions (`upload-incident`, `sync-hops`, `register-device`).
- **`presentation-assets/`** — Hackathon demo screenshots and QR code generator script.

## What Worked Live

- **Offline phone-to-phone SOS relay with zero internet** using Google Nearby Connections over BLE/Wi-Fi.
- Local persistence of emergency messages with Room on both sender and receiver devices.
- Companion responder dashboard with mock/demo simulation mode and Supabase integration structure.

## Known Limitations

- Built under a strict 24-hour hackathon deadline, so there are **minor UI bugs** that were left unfixed.
- Gateway cloud upload requires your own Supabase project and provisioned gateway/dispatcher accounts (not bundled in this repository).
- Live multi-hop internet bridging and full end-to-end production hardening need additional testing beyond the hackathon demo.

## Local Setup

### 1. Android App

1. Copy `local.properties.example` to `local.properties`.
2. Set `sdk.dir` to your local Android SDK path.
3. *(Optional, only for Gateway Mode)* Set `supabase.url` and `supabase.anon.key` to your own Supabase project values.
4. Open the project in Android Studio and build/run `:app` (or run `./gradlew assembleDebug`).

> **Note:** Signing keystores and passwords are read from `local.properties` or environment variables (`RELEASE_KEYSTORE_FILE`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`) and are never committed.

### 2. Web Dashboard (`dashboard/`)

```bash
cd dashboard
npm install
npm run dev
```

By default, the dashboard runs in **Demo Mode** with sample incidents. To connect it to Supabase, copy `dashboard/.env.example` to `dashboard/.env.local` and fill in your own project URL and public anon key (never put a `service_role` key in client code).

See [`dashboard/README.md`](dashboard/README.md) and [`backend/README.md`](backend/README.md) for more details on dashboard scripts, migrations, and Edge Functions.
