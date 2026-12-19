DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'saas_billing_worker') THEN
        CREATE ROLE saas_billing_worker WITH LOGIN PASSWORD 'worker_dev_password';
    END IF;
END
$$;

ALTER ROLE saas_billing_worker SET statement_timeout = '10s';
ALTER ROLE saas_billing_worker SET idle_in_transaction_session_timeout = '15s';
ALTER ROLE saas_billing_worker SET lock_timeout = '3s';
ALTER ROLE saas_billing_worker SET work_mem = '16MB';

GRANT USAGE ON SCHEMA public TO saas_billing_worker;
GRANT SELECT, INSERT ON TABLE billing_ledger TO saas_billing_worker;
GRANT SELECT, INSERT, UPDATE ON TABLE tenant_wallets TO saas_billing_worker;