INSERT INTO tenants (id, slug, deployment_mode, plan_tier, status)
VALUES
    ('0193c8f0-0000-7000-8000-000000000101', 'acme-pool', 'POOL', 'PRO', 'ACTIVE'),
    ('0193c8f0-0000-7000-8000-000000000102', 'globex-silo', 'SILO', 'ENTERPRISE', 'ACTIVE')
ON CONFLICT (slug) DO NOTHING;

INSERT INTO users (id, tenant_id, email, full_name)
VALUES
    ('0193c8f0-0000-7000-8000-000000000201', 'acme-pool', 'alice@acme.test', 'Alice Acme'),
    ('0193c8f0-0000-7000-8000-000000000202', 'globex-silo', 'bob@globex.test', 'Bob Globex')
ON CONFLICT (tenant_id, email) DO NOTHING;

INSERT INTO tenant_wallets (tenant_id, balance_cu, last_ledger_at)
VALUES
    ('acme-pool', 1000, now()),
    ('globex-silo', 5000, now())
ON CONFLICT (tenant_id) DO NOTHING;

INSERT INTO billing_ledger (
    id, event_id, tenant_id, actor_id, trace_id,
    operation, entry_type, credits_cu, pricing_version, http_status, occurred_at
)
VALUES
    ('0193c8f0-0000-7000-8000-000000000301', '0193c8f0-0000-7000-8000-000000000401',
     'acme-pool', 'user-alice', 'trace-init-1', 'POST /api/orders', 'CHARGE', 10, 'v1.0', 201, now()),
    ('0193c8f0-0000-7000-8000-000000000302', '0193c8f0-0000-7000-8000-000000000402',
     'acme-pool', 'user-alice', 'trace-init-2', 'POST /api/orders', 'REFUND', -10, 'v1.0', 500, now())
ON CONFLICT (event_id) DO NOTHING;