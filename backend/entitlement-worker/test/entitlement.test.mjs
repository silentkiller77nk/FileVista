import assert from "node:assert/strict";
import test from "node:test";
import {
  mapPlaySubscriptionToEntitlement,
  sha256Hex,
  validateVerifyPayload
} from "../src/playApi.ts";
import { SlidingWindowRateLimiter } from "../src/rateLimit.ts";

const NOW = 1_750_000_000_000;
const FUTURE_ISO = new Date(NOW + 30 * 24 * 60 * 60 * 1000).toISOString();
const PAST_ISO = new Date(NOW - 60_000).toISOString();

test("mapPlaySubscriptionToEntitlement maps ACTIVE personal and business subscriptions", () => {
  const personal = mapPlaySubscriptionToEntitlement(
    {
      subscriptionState: "SUBSCRIPTION_STATE_ACTIVE",
      lineItems: [
        {
          productId: "filevista_personal_premium",
          expiryTime: FUTURE_ISO,
          autoRenewingPlan: { autoRenewEnabled: true },
          offerDetails: { basePlanId: "monthly" }
        }
      ]
    },
    "filevista_personal_premium",
    NOW
  );
  assert.equal(personal.status, "ACTIVE");
  assert.equal(personal.tier, "PERSONAL_PREMIUM");
  assert.equal(personal.billingPeriod, "MONTHLY");
  assert.equal(personal.lifecycleState, "ACTIVE");
  assert.equal(personal.autoRenewing, true);

  const business = mapPlaySubscriptionToEntitlement(
    {
      subscriptionState: "SUBSCRIPTION_STATE_ACTIVE",
      lineItems: [
        {
          productId: "filevista_business_premium",
          expiryTime: FUTURE_ISO,
          autoRenewingPlan: { autoRenewEnabled: false },
          offerDetails: { basePlanId: "annual" }
        }
      ]
    },
    "filevista_business_premium",
    NOW
  );
  assert.equal(business.status, "ACTIVE");
  assert.equal(business.tier, "BUSINESS_PREMIUM");
  assert.equal(business.billingPeriod, "ANNUAL");
  assert.equal(business.autoRenewing, false);
});

test("mapPlaySubscriptionToEntitlement maps GRACE_PERIOD, ON_HOLD, PAUSED, PENDING, CANCELED, and EXPIRED", () => {
  const grace = mapPlaySubscriptionToEntitlement(
    {
      subscriptionState: "SUBSCRIPTION_STATE_IN_GRACE_PERIOD",
      lineItems: [{ productId: "filevista_personal_premium", expiryTime: FUTURE_ISO }]
    },
    "filevista_personal_premium",
    NOW
  );
  assert.equal(grace.lifecycleState, "GRACE_PERIOD");
  assert.equal(grace.tier, "PERSONAL_PREMIUM");

  const onHold = mapPlaySubscriptionToEntitlement(
    { subscriptionState: "SUBSCRIPTION_STATE_ON_HOLD" },
    "filevista_business_premium",
    NOW
  );
  assert.equal(onHold.lifecycleState, "ON_HOLD");
  assert.equal(onHold.tier, "FREE");

  const paused = mapPlaySubscriptionToEntitlement(
    { subscriptionState: "SUBSCRIPTION_STATE_PAUSED" },
    "filevista_business_premium",
    NOW
  );
  assert.equal(paused.lifecycleState, "ON_HOLD");
  assert.equal(paused.tier, "FREE");

  const pending = mapPlaySubscriptionToEntitlement(
    { subscriptionState: "SUBSCRIPTION_STATE_PENDING" },
    "filevista_personal_premium",
    NOW
  );
  assert.equal(pending.lifecycleState, "PENDING");
  assert.equal(pending.tier, "FREE");

  const canceledFuture = mapPlaySubscriptionToEntitlement(
    {
      subscriptionState: "SUBSCRIPTION_STATE_CANCELED",
      lineItems: [{ productId: "filevista_business_premium", expiryTime: FUTURE_ISO }]
    },
    "filevista_business_premium",
    NOW
  );
  assert.equal(canceledFuture.lifecycleState, "ACTIVE");
  assert.equal(canceledFuture.tier, "BUSINESS_PREMIUM");

  const canceledPast = mapPlaySubscriptionToEntitlement(
    {
      subscriptionState: "SUBSCRIPTION_STATE_CANCELED",
      lineItems: [{ productId: "filevista_business_premium", expiryTime: PAST_ISO }]
    },
    "filevista_business_premium",
    NOW
  );
  assert.equal(canceledPast.lifecycleState, "EXPIRED");
  assert.equal(canceledPast.tier, "FREE");

  const expired = mapPlaySubscriptionToEntitlement(
    { subscriptionState: "SUBSCRIPTION_STATE_EXPIRED" },
    "filevista_personal_premium",
    NOW
  );
  assert.equal(expired.lifecycleState, "EXPIRED");
  assert.equal(expired.tier, "FREE");
});

test("sha256Hex produces stable 64-char lowercase hex hash", async () => {
  const hash1 = await sha256Hex("sample_purchase_token");
  const hash2 = await sha256Hex("sample_purchase_token");
  assert.equal(hash1, hash2);
  assert.equal(hash1.length, 64);
  assert.match(hash1, /^[0-9a-f]{64}$/);
});

test("validateVerifyPayload rejects malformed payloads, unknown products, and package mismatch", () => {
  const valid = validateVerifyPayload(
    {
      purchaseToken: "tok_abc",
      productId: "filevista_personal_premium",
      packageName: "com.filevista.app"
    },
    "com.filevista.app"
  );
  assert.equal(valid.ok, true);

  assert.equal(validateVerifyPayload(null, "com.filevista.app").ok, false);
  assert.equal(
    validateVerifyPayload(
      { purchaseToken: "tok", productId: "unknown_sku", packageName: "com.filevista.app" },
      "com.filevista.app"
    ).ok,
    false
  );
  assert.equal(
    validateVerifyPayload(
      { purchaseToken: "tok", productId: "filevista_business_premium", packageName: "com.evil.clone" },
      "com.filevista.app"
    ).ok,
    false
  );
});

test("SlidingWindowRateLimiter enforces cap and resets after window expires", () => {
  const limiter = new SlidingWindowRateLimiter(2, 60_000);
  assert.equal(limiter.check("1.2.3.4", 1_000).allowed, true);
  assert.equal(limiter.check("1.2.3.4", 2_000).allowed, true);
  const blocked = limiter.check("1.2.3.4", 3_000);
  assert.equal(blocked.allowed, false);
  assert.ok(blocked.retryAfterSeconds >= 1);

  assert.equal(limiter.check("5.6.7.8", 3_000).allowed, true);
  assert.equal(limiter.check("1.2.3.4", 61_001).allowed, true);
});
