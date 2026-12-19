-- =========================================================================
-- 1. Materialized Wallet Snapshot (updated asynchronously by worker/reconciler)
-- Never updated synchronously inside live HTTP requests.
-- =========================================================================
CREATE TABLE IF NOT EXISTS tenant_wallets (
    tenant_id       VARCHAR(64) PRIMARY KEY
                    CHECK (btrim(tenant_id) <> ''),
    balance_cu      BIGINT NOT NULL DEFAULT 0,
    last_ledger_at  TIMESTAMPTZ,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- =========================================================================
-- 2. Append-Only Billing Ledger
-- Sign convention: CHARGE > 0, REFUND < 0, ADJUSTMENT != 0.
-- No FK to tenants.slug so Full Silo DBs stay decoupled from Control Plane DB.
-- =========================================================================
CREATE TABLE IF NOT EXISTS billing_ledger (
    id              UUID PRIMARY KEY,                     -- UUIDv7
    event_id        UUID NOT NULL UNIQUE,                 -- Kafka idempotency key
    tenant_id       VARCHAR(64) NOT NULL
                    CHECK (btrim(tenant_id) <> ''),
    actor_id        VARCHAR(128) NOT NULL,
    trace_id        VARCHAR(64),
    operation       VARCHAR(128) NOT NULL,
    entry_type      VARCHAR(16) NOT NULL
                    CHECK (entry_type IN ('CHARGE', 'REFUND', 'ADJUSTMENT')),
    credits_cu      BIGINT NOT NULL,
    pricing_version VARCHAR(32) NOT NULL,
    http_status     SMALLINT,
    occurred_at     TIMESTAMPTZ NOT NULL,
    recorded_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_billing_ledger_sign CHECK (
        (entry_type = 'CHARGE' AND credits_cu > 0)
        OR (entry_type = 'REFUND' AND credits_cu < 0)
        OR (entry_type = 'ADJUSTMENT' AND credits_cu <> 0)
    )
);

CREATE INDEX IF NOT EXISTS idx_billing_ledger_tenant_time
    ON billing_ledger (tenant_id, occurred_at DESC);

-- Block UPDATE/DELETE so the ledger remains strictly append-only
CREATE OR REPLACE FUNCTION prevent_billing_ledger_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'billing_ledger is append-only; % is not allowed', TG_OP;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_billing_ledger_immutable ON billing_ledger;
CREATE TRIGGER trg_billing_ledger_immutable
    BEFORE UPDATE OR DELETE ON billing_ledger
    FOR EACH ROW
    EXECUTE FUNCTION prevent_billing_ledger_mutation();

-- =========================================================================
-- 3. Row-Level Security (consistent with 02_init_tenancy.sql)
-- =========================================================================
ALTER TABLE tenant_wallets ENABLE ROW LEVEL SECURITY;
ALTER TABLE tenant_wallets FORCE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS tenant_wallets_isolation ON tenant_wallets;
CREATE POLICY tenant_wallets_isolation ON tenant_wallets
    USING (tenant_id = NULLIF(current_setting('app.current_tenant', true), ''))
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant', true), ''));

ALTER TABLE billing_ledger ENABLE ROW LEVEL SECURITY;
ALTER TABLE billing_ledger FORCE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS billing_ledger_isolation ON billing_ledger;
CREATE POLICY billing_ledger_isolation ON billing_ledger
    USING (tenant_id = NULLIF(current_setting('app.current_tenant', true), ''))
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant', true), ''));

-- =========================================================================
-- 4. Least-Privilege Grants for saas_app_user
-- App can read wallets & ledger, and insert ledger rows if needed,
-- but cannot UPDATE wallets or mutate/delete ledger entries.
-- =========================================================================
GRANT SELECT ON TABLE tenant_wallets TO saas_app_user;
GRANT SELECT, INSERT ON TABLE billing_ledger TO saas_app_user;