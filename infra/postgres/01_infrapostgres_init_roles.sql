DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'saas_app_user') THEN
        CREATE ROLE saas_app_user WITH LOGIN PASSWORD 'dev_password';
    END IF;
END
$$;

ALTER ROLE saas_app_user SET statement_timeout = '3s';
ALTER ROLE saas_app_user SET idle_in_transaction_session_timeout = '10s';
ALTER ROLE saas_app_user SET lock_timeout = '2s';
ALTER ROLE saas_app_user SET work_mem = '16MB';