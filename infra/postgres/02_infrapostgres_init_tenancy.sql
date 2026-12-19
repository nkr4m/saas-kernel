-- =========================================================================
-- 1. Control Plane Registry
-- In production this lives in a separate Control Plane database.
-- Kept here for local Docker dev convenience.
-- =========================================================================
CREATE TABLE IF NOT EXISTS tenants (
    id              UUID PRIMARY KEY,                     -- UUIDv7 generated in Java
    slug            VARCHAR(64) NOT NULL UNIQUE,
    deployment_mode VARCHAR(16) NOT NULL
                    CHECK (deployment_mode IN ('POOL', 'SILO')),
    plan_tier       VARCHAR(32) NOT NULL DEFAULT 'FREE',
    status          VARCHAR(16) NOT NULL DEFAULT 'ACTIVE'
                    CHECK (status IN ('ACTIVE', 'SUSPENDED', 'MIGRATING')),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- =========================================================================
-- 2. Application Plane Table (IDENTICAL schema in Pool and Full Silo DBs)
-- =========================================================================
CREATE TABLE IF NOT EXISTS users (
    id          UUID PRIMARY KEY,                         -- UUIDv7 (collision-free Silo <-> Pool)
    tenant_id   VARCHAR(64) NOT NULL
                CHECK (btrim(tenant_id) <> ''),
    email       VARCHAR(255) NOT NULL,
    full_name   VARCHAR(255),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_users_tenant_email UNIQUE (tenant_id, email)
);

CREATE INDEX IF NOT EXISTS idx_users_tenant_id ON users (tenant_id);

-- =========================================================================
-- 3. Row-Level Security (matches TenantAwareDataSource's app.current_tenant)
-- =========================================================================
ALTER TABLE users ENABLE ROW LEVEL SECURITY;
ALTER TABLE users FORCE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS tenant_isolation_policy ON users;
CREATE POLICY tenant_isolation_policy ON users
    USING (tenant_id = NULLIF(current_setting('app.current_tenant', true), ''))
    WITH CHECK (tenant_id = NULLIF(current_setting('app.current_tenant', true), ''));

-- =========================================================================
-- 4. Least-Privilege Grants for saas_app_user (non-superuser from 01)
-- Note: superusers bypass RLS, so the Spring Boot app must connect as this role.
-- =========================================================================
GRANT USAGE ON SCHEMA public TO saas_app_user;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE users TO saas_app_user;