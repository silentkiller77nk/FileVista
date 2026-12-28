# FileVista Entitlement Worker (Cloudflare Workers + D1 — ₹0 Free Tier)

Server-side Google Play subscription verification and Real-Time Developer Notifications (RTDN) backend with zero heavy npm dependencies. Stores **only** SHA-256 hashed purchase tokens and subscription state — never user files, document contents, or payment card data.

## Prerequisites
- Cloudflare account (Free tier supports Workers + D1).
- Node.js 20+ and `npx wrangler`.
- Google Play Console service account JSON with **View financial data** / **Manage orders and subscriptions** access for `com.filevista.app`.

## 1. Create D1 Database & Apply Schema
```bash
cd backend/entitlement-worker
npx wrangler d1 create filevista-entitlements
```
Copy the returned `database_id` into `wrangler.toml`, then apply the migration:
```bash
npm run db:migrate:remote
```

## 2. Configure Secrets (Never Commit Values)
```bash
npx wrangler secret put GOOGLE_SERVICE_ACCOUNT_JSON
npx wrangler secret put RTDN_WEBHOOK_TOKEN
```
Generate a strong random token for `RTDN_WEBHOOK_TOKEN` (32+ bytes).

## 3. Deploy & Verify
```bash
npm run test
npm run deploy
curl https://<your-worker>.workers.dev/health
```

## 4. Connect Google Play RTDN (Pub/Sub Push)
1. In Google Cloud Console, create a Pub/Sub topic for Play RTDN and grant `google-play-developer-notifications@system.gserviceaccount.com` the **Pub/Sub Publisher** role.
2. Add a **Push** subscription pointing to:
   `https://<your-worker>.workers.dev/v1/billing/rtdn?token=<RTDN_WEBHOOK_TOKEN>`
3. In Google Play Console → **Monetization setup**, enter the Pub/Sub topic name and send a test notification.

## 5. Wire Android Build
Pass the deployed HTTPS base URL at build time without committing it:
```powershell
.\gradlew.bat :app:bundleRelease -PFILEVISTA_ENTITLEMENT_API_URL=https://<your-worker>.workers.dev
```
Or set environment variable `FILEVISTA_ENTITLEMENT_API_URL`.
