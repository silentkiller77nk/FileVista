-- FileVista Entitlement Worker D1 Schema (SQLite)
-- Zero file contents, zero document paths, zero payment card details.
-- Indexed for 1M+ subscribers and future V2 Business Team Accounts.

CREATE TABLE IF NOT EXISTS entitlements (
    purchase_token_hash TEXT PRIMARY KEY,
    package_name TEXT NOT NULL,
    product_id TEXT NOT NULL,
    base_plan_id TEXT,
    tier TEXT NOT NULL CHECK (tier IN ('FREE', 'PERSONAL_PREMIUM', 'BUSINESS_PREMIUM')),
    billing_period TEXT CHECK (billing_period IN ('MONTHLY', 'ANNUAL') OR billing_period IS NULL),
    lifecycle_state TEXT NOT NULL CHECK (
        lifecycle_state IN ('NONE', 'ACTIVE', 'GRACE_PERIOD', 'ON_HOLD', 'PENDING', 'EXPIRED')
    ),
    expiry_epoch_ms INTEGER NOT NULL DEFAULT 0,
    auto_renewing INTEGER NOT NULL DEFAULT 0,
    last_verified_ms INTEGER NOT NULL,
    updated_at_ms INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_entitlements_expiry ON entitlements (expiry_epoch_ms);
CREATE INDEX IF NOT EXISTS idx_entitlements_lifecycle ON entitlements (lifecycle_state);
CREATE INDEX IF NOT EXISTS idx_entitlements_product ON entitlements (product_id);

CREATE TABLE IF NOT EXISTS rtdn_events (
    message_id TEXT PRIMARY KEY,
    notification_type INTEGER NOT NULL,
    product_id TEXT NOT NULL,
    purchase_token_hash TEXT NOT NULL,
    event_time_ms INTEGER NOT NULL,
    processed_at_ms INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_rtdn_token_hash ON rtdn_events (purchase_token_hash);

-- Future V2 Team / Multi-Business Account tables (unused in V1 offline flow).
CREATE TABLE IF NOT EXISTS businesses (
    business_id TEXT PRIMARY KEY,
    owner_user_id TEXT NOT NULL,
    name TEXT NOT NULL,
    created_at_ms INTEGER NOT NULL,
    updated_at_ms INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_businesses_owner ON businesses (owner_user_id);

CREATE TABLE IF NOT EXISTS business_members (
    business_id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    role TEXT NOT NULL CHECK (role IN ('ADMIN', 'EDITOR', 'VIEWER')),
    membership_status TEXT NOT NULL CHECK (membership_status IN ('ACTIVE', 'INVITED', 'SUSPENDED')),
    permissions_json TEXT NOT NULL DEFAULT '{}',
    updated_at_ms INTEGER NOT NULL,
    PRIMARY KEY (business_id, user_id),
    FOREIGN KEY (business_id) REFERENCES businesses (business_id) ON DELETE CASCADE
);
