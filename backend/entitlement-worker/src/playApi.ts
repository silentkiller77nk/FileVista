export type SubscriptionTier = "FREE" | "PERSONAL_PREMIUM" | "BUSINESS_PREMIUM";
export type BillingPeriod = "MONTHLY" | "ANNUAL" | null;
export type LifecycleState =
  | "NONE"
  | "ACTIVE"
  | "GRACE_PERIOD"
  | "ON_HOLD"
  | "PENDING"
  | "EXPIRED";

export interface GoogleServiceAccount {
  client_email: string;
  private_key: string;
  token_uri?: string;
}

export interface PlayLineItem {
  productId?: string;
  expiryTime?: string;
  autoRenewingPlan?: {
    autoRenewEnabled?: boolean;
  };
  offerDetails?: {
    basePlanId?: string;
  };
}

export interface PlaySubscriptionV2 {
  subscriptionState?: string;
  lineItems?: PlayLineItem[];
  acknowledgementState?: string;
}

export interface MappedEntitlement {
  status: "ACTIVE" | "GRACE_PERIOD" | "PENDING" | "ON_HOLD" | "EXPIRED" | "REJECTED";
  tier: SubscriptionTier;
  basePlanId: string | null;
  billingPeriod: BillingPeriod;
  lifecycleState: LifecycleState;
  expiryEpochMillis: number;
  lastVerifiedEpochMillis: number;
  autoRenewing: boolean;
}

const PRODUCT_PERSONAL = "filevista_personal_premium";
const PRODUCT_BUSINESS = "filevista_business_premium";
const GOOGLE_OAUTH_TOKEN_URL = "https://oauth2.googleapis.com/token";
const ANDROID_PUBLISHER_SCOPE = "https://www.googleapis.com/auth/androidpublisher";

export async function sha256Hex(input: string): Promise<string> {
  const bytes = new TextEncoder().encode(input);
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

export function validateVerifyPayload(
  body: unknown,
  expectedPackageName: string
): { ok: true; purchaseToken: string; productId: string; packageName: string } | { ok: false; error: string } {
  if (!body || typeof body !== "object") {
    return { ok: false, error: "Request body must be a JSON object." };
  }
  const obj = body as Record<string, unknown>;
  const purchaseToken = typeof obj.purchaseToken === "string" ? obj.purchaseToken.trim() : "";
  const productId = typeof obj.productId === "string" ? obj.productId.trim() : "";
  const packageName = typeof obj.packageName === "string" ? obj.packageName.trim() : "";

  if (!purchaseToken || purchaseToken.length > 4096) {
    return { ok: false, error: "Invalid or missing purchaseToken." };
  }
  if (productId !== PRODUCT_PERSONAL && productId !== PRODUCT_BUSINESS) {
    return { ok: false, error: "Unsupported productId." };
  }
  if (packageName !== expectedPackageName) {
    return { ok: false, error: "Package name mismatch." };
  }
  return { ok: true, purchaseToken, productId, packageName };
}

export function mapPlaySubscriptionToEntitlement(
  playResponse: PlaySubscriptionV2,
  requestedProductId: string,
  nowMs: number
): MappedEntitlement {
  const lineItem =
    playResponse.lineItems?.find((li) => li.productId === requestedProductId) ??
    playResponse.lineItems?.[0];

  const basePlanId = lineItem?.offerDetails?.basePlanId?.trim().toLowerCase() ?? null;
  const billingPeriod: BillingPeriod =
    basePlanId === "annual" ? "ANNUAL" : basePlanId === "monthly" ? "MONTHLY" : null;

  const expiryMs = lineItem?.expiryTime ? Date.parse(lineItem.expiryTime) : 0;
  const safeExpiryMs = Number.isFinite(expiryMs) && expiryMs > 0 ? expiryMs : 0;
  const autoRenewing = Boolean(lineItem?.autoRenewingPlan?.autoRenewEnabled);

  const paidTier: SubscriptionTier =
    requestedProductId === PRODUCT_BUSINESS
      ? "BUSINESS_PREMIUM"
      : requestedProductId === PRODUCT_PERSONAL
        ? "PERSONAL_PREMIUM"
        : "FREE";

  const playState = (playResponse.subscriptionState ?? "").toUpperCase();
  let lifecycleState: LifecycleState;
  let status: MappedEntitlement["status"];
  let tier: SubscriptionTier = paidTier;

  switch (playState) {
    case "SUBSCRIPTION_STATE_ACTIVE":
      if (safeExpiryMs > 0 && safeExpiryMs < nowMs) {
        lifecycleState = "EXPIRED";
        status = "EXPIRED";
        tier = "FREE";
      } else {
        lifecycleState = "ACTIVE";
        status = "ACTIVE";
      }
      break;
    case "SUBSCRIPTION_STATE_IN_GRACE_PERIOD":
      lifecycleState = "GRACE_PERIOD";
      status = "GRACE_PERIOD";
      break;
    case "SUBSCRIPTION_STATE_CANCELED":
      if (safeExpiryMs > nowMs) {
        lifecycleState = "ACTIVE";
        status = "ACTIVE";
      } else {
        lifecycleState = "EXPIRED";
        status = "EXPIRED";
        tier = "FREE";
      }
      break;
    case "SUBSCRIPTION_STATE_ON_HOLD":
    case "SUBSCRIPTION_STATE_PAUSED":
      lifecycleState = "ON_HOLD";
      status = "ON_HOLD";
      tier = "FREE";
      break;
    case "SUBSCRIPTION_STATE_PENDING":
    case "SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED":
      lifecycleState = "PENDING";
      status = "PENDING";
      tier = "FREE";
      break;
    case "SUBSCRIPTION_STATE_EXPIRED":
      lifecycleState = "EXPIRED";
      status = "EXPIRED";
      tier = "FREE";
      break;
    default:
      lifecycleState = "EXPIRED";
      status = "REJECTED";
      tier = "FREE";
      break;
  }

  return {
    status,
    tier,
    basePlanId,
    billingPeriod,
    lifecycleState,
    expiryEpochMillis: safeExpiryMs,
    lastVerifiedEpochMillis: nowMs,
    autoRenewing
  };
}

function base64UrlEncodeBytes(bytes: Uint8Array): string {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function base64UrlEncodeString(text: string): string {
  return base64UrlEncodeBytes(new TextEncoder().encode(text));
}

function pemToArrayBuffer(pem: string): ArrayBuffer {
  const cleaned = pem
    .replace(/-----BEGIN [A-Z ]+-----/g, "")
    .replace(/-----END [A-Z ]+-----/g, "")
    .replace(/\s+/g, "");
  const binary = atob(cleaned);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes.buffer;
}

export async function fetchGoogleAccessToken(
  serviceAccount: GoogleServiceAccount,
  nowMs: number = Date.now()
): Promise<string> {
  const iat = Math.floor(nowMs / 1000);
  const tokenUri = serviceAccount.token_uri || GOOGLE_OAUTH_TOKEN_URL;

  const header = base64UrlEncodeString(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claim = base64UrlEncodeString(
    JSON.stringify({
      iss: serviceAccount.client_email,
      scope: ANDROID_PUBLISHER_SCOPE,
      aud: tokenUri,
      iat,
      exp: iat + 3600
    })
  );
  const unsigned = `${header}.${claim}`;

  const cryptoKey = await crypto.subtle.importKey(
    "pkcs8",
    pemToArrayBuffer(serviceAccount.private_key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    cryptoKey,
    new TextEncoder().encode(unsigned)
  );
  const assertion = `${unsigned}.${base64UrlEncodeBytes(new Uint8Array(signature))}`;

  const resp = await fetch(tokenUri, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion
    })
  });
  if (!resp.ok) {
    throw new Error(`OAuth token exchange failed (${resp.status}).`);
  }
  const json = (await resp.json()) as { access_token?: string };
  if (!json.access_token) {
    throw new Error("OAuth response missing access_token.");
  }
  return json.access_token;
}

export async function fetchPlaySubscriptionV2(
  packageName: string,
  purchaseToken: string,
  accessToken: string
): Promise<{ status: number; data: PlaySubscriptionV2 | null }> {
  const encodedPkg = encodeURIComponent(packageName);
  const encodedTok = encodeURIComponent(purchaseToken);
  const url = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${encodedPkg}/purchases/subscriptionsv2/tokens/${encodedTok}`;
  const resp = await fetch(url, {
    method: "GET",
    headers: {
      Authorization: `Bearer ${accessToken}`,
      Accept: "application/json"
    }
  });
  if (resp.status === 404 || resp.status === 400 || resp.status === 401 || resp.status === 403) {
    return { status: resp.status, data: null };
  }
  if (!resp.ok) {
    throw new Error(`Play Developer API error (${resp.status}).`);
  }
  const data = (await resp.json()) as PlaySubscriptionV2;
  return { status: 200, data };
}
