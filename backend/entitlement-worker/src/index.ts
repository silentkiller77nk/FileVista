import {
  fetchGoogleAccessToken,
  fetchPlaySubscriptionV2,
  mapPlaySubscriptionToEntitlement,
  sha256Hex,
  validateVerifyPayload
} from "./playApi.ts";
import type { GoogleServiceAccount, MappedEntitlement } from "./playApi.ts";
import { SlidingWindowRateLimiter } from "./rateLimit.ts";

interface D1PreparedStatement {
  bind(...values: unknown[]): D1PreparedStatement;
  first<T = Record<string, unknown>>(): Promise<T | null>;
  run(): Promise<unknown>;
}

interface D1Database {
  prepare(query: string): D1PreparedStatement;
}

export interface Env {
  DB: D1Database;
  ANDROID_PACKAGE_NAME: string;
  GOOGLE_SERVICE_ACCOUNT_JSON: string;
  RTDN_WEBHOOK_TOKEN: string;
}

const rateLimiter = new SlidingWindowRateLimiter(30, 60_000);

function jsonResponse(payload: unknown, status: number = 200, extraHeaders?: Record<string, string>): Response {
  return new Response(JSON.stringify(payload), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      ...extraHeaders
    }
  });
}

function getClientKey(request: Request): string {
  return (
    request.headers.get("CF-Connecting-IP") ||
    request.headers.get("X-Forwarded-For")?.split(",")[0]?.trim() ||
    "unknown"
  );
}

async function upsertEntitlement(
  db: D1Database,
  tokenHash: string,
  packageName: string,
  productId: string,
  mapped: MappedEntitlement,
  nowMs: number
): Promise<void> {
  await db
    .prepare(
      `INSERT INTO entitlements (
        purchase_token_hash, package_name, product_id, base_plan_id, tier, billing_period,
        lifecycle_state, expiry_epoch_ms, auto_renewing, last_verified_ms, updated_at_ms
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
      ON CONFLICT(purchase_token_hash) DO UPDATE SET
        package_name = excluded.package_name,
        product_id = excluded.product_id,
        base_plan_id = excluded.base_plan_id,
        tier = excluded.tier,
        billing_period = excluded.billing_period,
        lifecycle_state = excluded.lifecycle_state,
        expiry_epoch_ms = excluded.expiry_epoch_ms,
        auto_renewing = excluded.auto_renewing,
        last_verified_ms = excluded.last_verified_ms,
        updated_at_ms = excluded.updated_at_ms`
    )
    .bind(
      tokenHash,
      packageName,
      productId,
      mapped.basePlanId,
      mapped.tier,
      mapped.billingPeriod,
      mapped.lifecycleState,
      mapped.expiryEpochMillis,
      mapped.autoRenewing ? 1 : 0,
      mapped.lastVerifiedEpochMillis,
      nowMs
    )
    .run();
}

function timingSafeEqual(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}

async function verifyAndPersist(
  env: Env,
  purchaseToken: string,
  productId: string,
  packageName: string,
  nowMs: number
): Promise<Response> {
  const serviceAccount = JSON.parse(env.GOOGLE_SERVICE_ACCOUNT_JSON) as GoogleServiceAccount;
  const accessToken = await fetchGoogleAccessToken(serviceAccount, nowMs);
  const playResult = await fetchPlaySubscriptionV2(packageName, purchaseToken, accessToken);
  if (!playResult.data) {
    return jsonResponse(
      { status: "REJECTED", reason: "Purchase could not be verified with Google Play." },
      playResult.status === 404 ? 404 : 403
    );
  }
  const mapped = mapPlaySubscriptionToEntitlement(playResult.data, productId, nowMs);
  const tokenHash = await sha256Hex(purchaseToken);
  await upsertEntitlement(env.DB, tokenHash, packageName, productId, mapped, nowMs);
  return jsonResponse({
    status: mapped.status,
    tier: mapped.tier,
    billingPeriod: mapped.billingPeriod,
    lifecycleState: mapped.lifecycleState,
    expiryEpochMillis: mapped.expiryEpochMillis,
    lastVerifiedEpochMillis: mapped.lastVerifiedEpochMillis,
    autoRenewing: mapped.autoRenewing
  });
}

async function handleVerify(request: Request, env: Env): Promise<Response> {
  const limit = rateLimiter.check(getClientKey(request));
  if (!limit.allowed) {
    return jsonResponse(
      { status: "RATE_LIMITED", error: "Too many verification requests." },
      429,
      { "Retry-After": String(limit.retryAfterSeconds) }
    );
  }

  let body: unknown;
  try {
    body = await request.json();
  } catch {
    return jsonResponse({ status: "REJECTED", error: "Malformed JSON body." }, 400);
  }

  const expectedPkg = env.ANDROID_PACKAGE_NAME || "com.filevista.app";
  const validated = validateVerifyPayload(body, expectedPkg);
  if (!validated.ok) {
    return jsonResponse({ status: "REJECTED", error: validated.error }, 400);
  }

  if (!env.GOOGLE_SERVICE_ACCOUNT_JSON) {
    return jsonResponse({ status: "UNAVAILABLE", error: "Verification service not configured." }, 503);
  }

  try {
    return await verifyAndPersist(
      env,
      validated.purchaseToken,
      validated.productId,
      validated.packageName,
      Date.now()
    );
  } catch (err) {
    const message = err instanceof Error ? err.message : "Upstream verification failure.";
    return jsonResponse({ status: "UNAVAILABLE", error: message }, 502);
  }
}

async function handleRtdn(request: Request, env: Env, url: URL): Promise<Response> {
  const providedToken =
    request.headers.get("X-RTDN-Token") ||
    url.searchParams.get("token") ||
    "";
  if (!env.RTDN_WEBHOOK_TOKEN || !timingSafeEqual(providedToken, env.RTDN_WEBHOOK_TOKEN)) {
    return jsonResponse({ ok: false, error: "Unauthorized." }, 401);
  }

  let envelope: { message?: { messageId?: string; data?: string } };
  try {
    envelope = (await request.json()) as { message?: { messageId?: string; data?: string } };
  } catch {
    return jsonResponse({ ok: false, error: "Invalid Pub/Sub JSON." }, 400);
  }

  const messageId = envelope.message?.messageId?.trim() ?? "";
  const encodedData = envelope.message?.data?.trim() ?? "";
  if (!messageId || !encodedData) {
    return jsonResponse({ ok: true, ignored: true });
  }

  const existingEvent = await env.DB
    .prepare("SELECT message_id FROM rtdn_events WHERE message_id = ?")
    .bind(messageId)
    .first();
  if (existingEvent) {
    return jsonResponse({ ok: true, duplicate: true });
  }

  let notification: {
    packageName?: string;
    eventTimeMillis?: string;
    subscriptionNotification?: {
      notificationType?: number;
      purchaseToken?: string;
      subscriptionId?: string;
    };
  };
  try {
    notification = JSON.parse(atob(encodedData));
  } catch {
    return jsonResponse({ ok: false, error: "Invalid base64 notification payload." }, 400);
  }

  const sub = notification.subscriptionNotification;
  if (!sub?.purchaseToken || !sub.subscriptionId) {
    return jsonResponse({ ok: true, ignored: true });
  }

  const expectedPkg = env.ANDROID_PACKAGE_NAME || "com.filevista.app";
  if (notification.packageName && notification.packageName !== expectedPkg) {
    return jsonResponse({ ok: false, error: "Package mismatch." }, 400);
  }

  const nowMs = Date.now();
  const tokenHash = await sha256Hex(sub.purchaseToken);
  const eventTimeMs = Number.parseInt(notification.eventTimeMillis ?? "", 10) || nowMs;

  if (!env.GOOGLE_SERVICE_ACCOUNT_JSON) {
    return jsonResponse({ ok: false, error: "Verification service not configured." }, 503);
  }

  try {
    await verifyAndPersist(env, sub.purchaseToken, sub.subscriptionId, expectedPkg, nowMs);
  } catch (err) {
    const message = err instanceof Error ? err.message : "Failed to re-verify RTDN subscription.";
    return jsonResponse({ ok: false, error: message }, 502);
  }

  await env.DB
    .prepare(
      `INSERT OR IGNORE INTO rtdn_events (
        message_id, notification_type, product_id, purchase_token_hash, event_time_ms, processed_at_ms
      ) VALUES (?, ?, ?, ?, ?, ?)`
    )
    .bind(
      messageId,
      sub.notificationType ?? 0,
      sub.subscriptionId,
      tokenHash,
      eventTimeMs,
      nowMs
    )
    .run();

  return jsonResponse({ ok: true, processed: true });
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);

    if (request.method === "GET" && url.pathname === "/health") {
      return jsonResponse({ ok: true, service: "filevista-entitlement-worker" });
    }
    if (request.method === "POST" && url.pathname === "/v1/billing/verify") {
      return handleVerify(request, env);
    }
    if (request.method === "POST" && url.pathname === "/v1/billing/rtdn") {
      return handleRtdn(request, env, url);
    }
    return jsonResponse({ ok: false, error: "Not found." }, 404);
  }
};
