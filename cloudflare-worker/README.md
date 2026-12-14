# Cloudflare Workers Free Stock Proxy — Deployment & Setup Guide

This directory contains the **Cloudflare Workers Free** backend proxy for **Catholic Bible Verse Poster Maker** (`com.catholicstudio.bibleverseposter`).

- **Proxied providers:** `Pixabay` and `Unsplash` (via `GET /stock/search?provider=...` and `GET`/`POST /stock/unsplash/track-download`)
- **Direct public provider (NOT proxied):** `Openverse` connects directly from the Android app to `https://api.openverse.org/v1/images/` and requires no API key or Worker call.
- **No Firebase dependency in stock paths:** All stock search requests route strictly through Cloudflare Workers (for Pixabay & Unsplash) or direct public HTTPS (for Openverse). No Firebase Blaze plan is needed.

---

## Cloudflare Workers Free Limits & Honest Tradeoffs

- **Quota:** Workers Free includes **100,000 requests/day** across your account and **10 ms CPU time** per invocation (each proxy call performs lightweight JSON validation, one upstream `fetch`, and JSON normalization).
- **Rate limiting scope:** The built-in rate limiter (`src/rateLimiter.js`) uses bounded per-isolate memory rather than paid Cloudflare Durable Objects or KV writes. Limits reset if an edge isolate restarts or traffic hits a different Cloudflare data center.
- **Public Worker URL tradeoff:** Without Cloudflare Workers Paid WAF or App Check, the deployed `workers.dev` URL itself is reachable over HTTPS. Server-side protections prevent SSRF, reject unexpected query parameters, bound payload sizes/timeouts, normalize responses, and keep `PIXABAY_API_KEY` and `UNSPLASH_ACCESS_KEY` strictly inside Cloudflare Secrets—never inside the Android APK.

---

## Step-by-Step Deployment Instructions

### 1. Create a Free Cloudflare Account
1. Sign up or log in at https://dash.cloudflare.com/.
2. Stay on the **Free** plan — do **not** enable Durable Objects, Workers Paid, or billing upgrades for this stock proxy.

### 2. Install & Log In with Wrangler CLI (Option A — Recommended)
Run from this `cloudflare-worker/` directory:
```bash
npm run check
npm test
npx wrangler login
```
Your browser opens Cloudflare OAuth so Wrangler can authenticate without storing API tokens in git.

> **Option B — Cloudflare Dashboard (No local Wrangler required):**
> 1. In Cloudflare Dashboard, open **Workers & Pages → Create → Create Worker**.
> 2. Name it `bible-verse-poster-stock-proxy` and deploy the starter worker.
> 3. Click **Edit Code** and copy `src/index.js`, `src/handlers.js`, `src/validation.js`, `src/httpClient.js`, `src/normalizers.js`, and `src/rateLimiter.js` (or connect this repository).
> 4. Add **Secret** variables under **Settings → Variables and Secrets → Add → Secret** for `PIXABAY_API_KEY` and `UNSPLASH_ACCESS_KEY`.

### 3. Deploy the Worker (`wrangler deploy`)
```bash
npx wrangler deploy
```
Note the live HTTPS `workers.dev` URL printed after deployment (for example, `https://bible-verse-poster-stock-proxy.<your-subdomain>.workers.dev`).

### 4. Configure `PIXABAY_API_KEY` as a Worker Secret
1. Obtain your Pixabay API key from your Pixabay API account settings.
2. Upload it directly to Cloudflare Secrets (never paste it into `wrangler.toml`, `.env`, Kotlin files, or git):
```bash
npx wrangler secret put PIXABAY_API_KEY
```

### 5. Configure `UNSPLASH_ACCESS_KEY` as a Worker Secret
1. Obtain your Unsplash **Access Key** from your Unsplash Developer App dashboard.
2. **Never store or enter your Unsplash Secret Key** in Cloudflare Secrets or Android.
3. Upload only the Access Key:
```bash
npx wrangler secret put UNSPLASH_ACCESS_KEY
```

### 6. Test the Deployed Worker with `curl`

Test `/health` (returns zero secrets):
```bash
curl -sS "https://<your-worker-subdomain>.workers.dev/health"
```

Test Pixabay search:
```bash
curl -sS "https://<your-worker-subdomain>.workers.dev/stock/search?provider=pixabay&q=cross&per_page=3"
```

Test Unsplash search:
```bash
curl -sS "https://<your-worker-subdomain>.workers.dev/stock/search?provider=unsplash&query=chapel&per_page=3"
```

Confirm Openverse is rejected on the proxy (`400 UNSUPPORTED_PROVIDER`) and invalid input returns `400 VALIDATION_ERROR`:
```bash
curl -i "https://<your-worker-subdomain>.workers.dev/stock/search?provider=openverse&q=cross"
curl -i "https://<your-worker-subdomain>.workers.dev/stock/search?provider=pixabay&q=cross&per_page=2"
```

### 7. Wire the Worker Base URL into the Android Project
1. Copy `.env.example` to `.env` at the repository root (`.env` is gitignored):
   ```properties
   CLOUDFLARE_STOCK_PROXY_BASE_URL=https://<your-worker-subdomain>.workers.dev
   ```
   Use **only** the HTTPS base URL with no trailing slash and no API keys.
2. Rebuild the Android app so `BuildConfig.CLOUDFLARE_STOCK_PROXY_BASE_URL` updates.
3. Open **Settings → Online Stock Backgrounds** in the app:
   - **Pixabay** and **Unsplash** unlock cleanly when `CLOUDFLARE_STOCK_PROXY_BASE_URL` is configured.
   - **Openverse** works immediately via direct `https://api.openverse.org/v1/images/` requests regardless of Worker status.

### 8. Local Worker Development Note
To test locally with Wrangler without deploying, create `cloudflare-worker/.dev.vars` (gitignored, never committed) containing your local test keys, then run `npx wrangler dev`.
