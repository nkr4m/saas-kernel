# saas-kernel

A modular, multi-tenant **SaaS platform kernel** for Spring Boot (`3.4.5`) that delivers row-level tenant isolation, atomic credit metering with async ledger settlement, distributed rate limiting, and per-tenant dynamic observability through a single starter dependency.

Instead of scattering `WHERE tenant_id = ?`, Redis Lua calls, and logging guards across every microservice, consuming apps import `saas-kernel-spring-boot-starter`, configure YAML properties, and write standard controller and `JdbcClient` code.

---

## Core Pillars

| Pillar | Module | Backing Infra | What It Enforces |
| :--- | :--- | :--- | :--- |
| **Tenancy** | `tenancy` | PostgreSQL RLS (`saas_app_user`) | Resolves tenant context per request and wraps `DataSource` connections with `app.current_tenant` so cross-tenant reads/writes are blocked at the database layer. |
| **Containment** | `containment` | Redis (`token_bucket.lua`) | Enforces distributed per-tenant token-bucket rate limits and concurrency bulkheads (`max-concurrency`). Rejects excess load with `HTTP 429` (`retry_after_s`). |
| **Metering** | `metering` + `worker` | Redis Lua + Kafka + PostgreSQL | Reserves credit units (CU) atomically in Redis before execution (`HTTP 402` on exhaustion), rolls back on failures (e.g., `HTTP 500`), and settles successful charges asynchronously via Kafka (`saas.usage.events`) into an auditable, idempotent PostgreSQL ledger. |
| **Observability** | `observability` | Logback + Redis | Emits structured JSON logs with MDC `tenant_id` propagation and toggles `DEBUG` logging dynamically for a single tenant in Redis—with a `ThreadLocal` re-entrancy guard and TTL cache. |

---

## Architecture

```text
                        HTTP Request
              (X-Tenant-Id / X-Actor-Id / X-Plan-Tier)
                                |
                                v
  +-----------------------------------------------------------+
  |  TenantFilter         -> TenantContext + MDC (tenant_id)  |
  +-----------------------------------------------------------+
                                |
                                v
  +-----------------------------------------------------------+
  |  ContainmentFilter    -> Redis token_bucket.lua           |
  |                          + concurrency bulkhead (429)     |
  +-----------------------------------------------------------+
                                |
                                v
  +-----------------------------------------------------------+
  |  MeteringInterceptor  -> CostCalculator -> Redis wallet   |
  |                          credit:wallet:{<tenantId>} (402) |
  +-----------------------------------------------------------+
                                |
                +---------------+---------------+
                |                               |
          (Downstream OK)              (Downstream Error / 500)
                |                               |
                v                               v
  +---------------------------+   +---------------------------+
  | Controller / JdbcClient   |   | Redis rollback Lua        |
  | TenantAwareDataSource     |   | Restores reserved CU      |
  | set_config(current_tenant)|   | Skips Kafka publish       |
  +---------------------------+   +---------------------------+
                |
        +-------+-------+
        |               |
        v               v
  PostgreSQL RLS   Kafka (saas.usage.events)
  (saas_app_user)       |
                        v
                  worker service (saas_billing_worker)
                   |- Idempotent insert on event_id -> billing_ledger
                   '- GREATEST(last_ledger_at)      -> tenant_wallets

  Cross-cutting: Logback JSON (saas-kernel-logback.xml)
                 + DynamicPerTenantDebugTurboFilter
                   (ThreadLocal re-entrancy guard + TTL cache -> Redis debug:tenant:<id>)
```

---

## Key Engineering Design Decisions

* **Database-enforced isolation (defense in depth):** Consuming services connect as the non-superuser `saas_app_user` role. Even if a query omits a `tenant_id` predicate, PostgreSQL Row-Level Security returns zero rows unless `TenantAwareDataSource` sets `app.current_tenant`.
* **Redis Cluster–ready wallet keys:** Hot-path credit balances use hash tags (`credit:wallet:{<tenantId>}`) so multi-key Lua operations stay on the same hash slot.
* **Out-of-order & duplicate-safe settlement:** The `worker` service runs under a least-privilege `saas_billing_worker` role, deduplicates events by `event_id` in `billing_ledger`, and updates `tenant_wallets.last_ledger_at` using `GREATEST(...)` so delayed or replayed events never regress the watermark.
* **Rollback before publish:** Failed requests (such as unhandled `500` errors) restore reserved credits in Redis and skip emitting a Kafka billing event, keeping the ledger free of phantom charges.
* **Fail-safe dynamic debug filter:** A naive Logback `TurboFilter` querying Redis causes a `StackOverflowError` when Spring Data Redis logs at `DEBUG` inside `doGetConnection`. `DynamicPerTenantDebugTurboFilter` prevents this with a `ThreadLocal` re-entrancy guard, non-`DEBUG` short-circuiting, a bounded in-memory TTL cache (default `10s`, max `10,000` entries), and fail-open exception handling.
* **Configurable failure policy per pillar:** Containment and metering expose independent `fail-open` toggles so teams can prioritize availability for rate limiting (`fail-open: true`) while protecting revenue/quotas in metering (`fail-open: false`).

---

## Repository Layout

```text
saas-kernel/
├── core/             # Shared TenantContext, TenantPrincipal, CostCalculator contracts
├── tenancy/          # TenantFilter and TenantAwareDataSource (PostgreSQL RLS scoping)
├── containment/      # ContainmentFilter + lua/token_bucket.lua
├── metering/         # MeteringInterceptor + Lua scripts (credit_reserve, credit_consume,
│                     #   credit_rollback, credit_refund) + Kafka publisher
├── observability/    # saas-kernel-logback.xml + DynamicPerTenantDebugTurboFilter
├── autoconfigure/    # Spring Boot 3 AutoConfiguration classes + AutoConfiguration.imports
├── starter/          # saas-kernel-spring-boot-starter aggregator module
├── worker/           # Kafka -> PostgreSQL async billing settlement service
└── demo/             # Reference Spring Boot app exercising all four pillars end-to-end
```

Auto-configurations registered in `autoconfigure/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`:

* `io.saaskernel.autoconfigure.SaasObservabilityAutoConfiguration`
* `io.saaskernel.autoconfigure.SaasTenancyAutoConfiguration`
* `io.saaskernel.autoconfigure.SaasContainmentAutoConfiguration`
* `io.saaskernel.autoconfigure.SaasMeteringAutoConfiguration`

---

## Quick Start (Local Development)

### Prerequisites

* Java (verified locally on JDK 26; standard Spring Boot `3.4.5` stack)
* Apache Maven
* Docker & Docker Compose

### 1. Start Infrastructure

```bash
docker compose up -d
```

Local services exposed:

| Service | Address | Dev Credentials | Notes |
| :--- | :--- | :--- | :--- |
| PostgreSQL (`saas_kernel`) | `localhost:5432` | `postgres` / `postgres_password` | Superuser (bypasses RLS) |
| PostgreSQL App Role | `localhost:5432` | `saas_app_user` / `dev_password` | Non-superuser (RLS enforced) |
| PostgreSQL Worker Role | `localhost:5432` | `saas_billing_worker` / `worker_dev_password` | Least-privilege ledger writer (`05_init_worker_role.sql`) |
| Redis | `localhost:6379` | — | Wallets, token buckets, debug flags |
| Kafka (`3.8.1`) | `localhost:9092` | — | Topic: `saas.usage.events` |
| pgAdmin | `http://localhost:5050` | `admin@saaskernel.dev` / `admin` | Connect inside Docker using host `postgres` |

Seeded development tenants (`04_seed_dev.sql`):

* `acme-pool` (`alice@acme.test`, opening balance `1000` CU, plus two net-zero `POST /api/orders` seed entries: `CHARGE 10` and `REFUND -10`)
* `globex-silo` (`bob@globex.test`, opening balance `5000` CU)

### 2. Sync Redis Wallets

Seed the hot-path Redis wallets to match PostgreSQL:

```bash
docker compose exec redis redis-cli SET "credit:wallet:{acme-pool}" 1000
docker compose exec redis redis-cli SET "credit:wallet:{globex-silo}" 5000
```

### 3. Build & Run `worker` and `demo`

Install the shared modules first:

```bash
mvn -pl autoconfigure,starter -am clean install -DskipTests
```

Start the async billing worker in terminal 1:

```bash
mvn -pl worker spring-boot:run
```

Start the demo API (`http://localhost:8080`) in terminal 2:

```bash
mvn -pl demo spring-boot:run
```

> **Windows tip:** While `worker` is running, rebuild only the library modules you changed (e.g., `mvn -pl observability,autoconfigure,starter -am clean install -DskipTests`) rather than overwriting `worker`'s locked JAR.

---

## Using `saas-kernel-spring-boot-starter` in Your App

### 1. Add Dependencies (`pom.xml`)

Because `autoconfigure` declares web and JDBC dependencies as optional, your service adds `spring-boot-starter-web`, `spring-boot-starter-jdbc`, and `postgresql` alongside the starter:

```xml
<dependency>
    <groupId>io.saaskernel</groupId>
    <artifactId>saas-kernel-spring-boot-starter</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-web</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-jdbc</artifactId>
</dependency>
<dependency>
    <groupId>org.postgresql</groupId>
    <artifactId>postgresql</artifactId>
    <scope>runtime</scope>
</dependency>
```

### 2. Configure `application.yml`

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/saas_kernel
    username: saas_app_user
    password: dev_password
  data:
    redis:
      host: localhost
      port: 6379
  kafka:
    bootstrap-servers: localhost:9092

saas:
  kernel:
    tenancy:
      enabled: true
      wrap-datasource: true
      datasource-bean-name: dataSource
    observability:
      enabled: true
      slow-threshold-ms: 1000
      dynamic-debug:
        enabled: true
        key-prefix: "debug:tenant:"
        cache-ttl: 10s
    containment:
      enabled: true
      bucket-capacity: 6
      refill-per-second: 1.0
      max-concurrency: 2
      fail-open: true
    metering:
      enabled: true
      fail-open: false
      kafka-topic: saas.usage.events
      pricing-version: v1.0
      default-cost-per-request: 1
```

### 3. Enable Structured Logging (`logback-spring.xml`)

```xml
<configuration>
    <include resource="saas-kernel-logback.xml"/>
</configuration>
```

### 4. Override Route Credit Costs (`CostCalculator`)

```java
@Bean
public CostCalculator costCalculator() {
    return (method, routePattern, planTier) -> {
        if (routePattern == null) {
            return 0L;
        }
        return switch (routePattern) {
            case "/api/wallet" -> 0L;
            case "/api/users" -> 1L;
            case "/api/fail" -> 10L;
            case "/api/reports/heavy" -> 900L;
            default -> 0L;
        };
    };
}
```

---

## End-to-End Verification (`demo`)

### Demo Endpoints

| Endpoint | Method | Cost (CU) | Behavior Verified |
| :--- | :---: | :---: | :--- |
| `/api/users` | `GET` | `1` | RLS isolation via `JdbcClient` (`[]` without header, tenant-scoped rows with header) |
| `/api/wallet` | `GET` | `0` | Unbilled endpoint for burst rate-limit testing (`HTTP 429`) |
| `/api/reports/heavy` | `POST` | `900` | Heavy deduction (`201 Created`) and quota exhaustion (`402 Payment Required`) |
| `/api/fail` | `GET` | `10` | Throws `IllegalStateException` (`500`); verifies Redis credit rollback and skipped Kafka event |

### Smoke Test Commands

*(On Windows PowerShell, use `curl.exe` instead of `curl`.)*

```bash
# 1. RLS isolation: no header -> [], acme -> alice only, globex -> bob only
curl -s http://localhost:8080/api/users; echo ""
curl -s -H "X-Tenant-Id: acme-pool" -H "X-Actor-Id: user-alice" -H "X-Plan-Tier: PRO" http://localhost:8080/api/users; echo ""
curl -s -H "X-Tenant-Id: globex-silo" -H "X-Actor-Id: user-bob" -H "X-Plan-Tier: ENTERPRISE" http://localhost:8080/api/users; echo ""

# 2. Failure rollback: HTTP 500 restores 10 CU in Redis and skips Kafka
curl -i -s -H "X-Tenant-Id: acme-pool" -H "X-Actor-Id: user-alice" -H "X-Plan-Tier: PRO" http://localhost:8080/api/fail | head -n 1

# 3. Heavy charge (900 CU): 1st -> 201 (999 -> 99), 2nd -> 402 Payment Required
curl -i -s -X POST -H "X-Tenant-Id: acme-pool" -H "X-Actor-Id: user-alice" -H "X-Plan-Tier: PRO" http://localhost:8080/api/reports/heavy | head -n 1
curl -i -s -X POST -H "X-Tenant-Id: acme-pool" -H "X-Actor-Id: user-alice" -H "X-Plan-Tier: PRO" http://localhost:8080/api/reports/heavy | head -n 1

# 4. Containment rate limit: rapid burst triggers HTTP 429
for i in $(seq 1 8); do
  curl -s -o /dev/null -w "call $i -> HTTP %{http_code}\n" -H "X-Tenant-Id: acme-pool" http://localhost:8080/api/wallet
done
```

### Enable Dynamic Per-Tenant `DEBUG` Logging

Toggle `DEBUG` for one tenant only without restarting or flooding logs from other tenants (takes effect within `cache-ttl`, default `10s`):

```bash
docker compose exec redis redis-cli SET "debug:tenant:acme-pool" 1 EX 60
```

### Reconcile Redis vs. PostgreSQL Ledger

```bash
docker compose exec redis redis-cli MGET "credit:wallet:{acme-pool}" "credit:wallet:{globex-silo}"
```

```sql
SELECT
    w.tenant_id,
    COUNT(l.event_id) AS ledger_rows,
    COALESCE(SUM(l.credits_cu), 0) AS net_charged,
    w.balance_cu AS wallet_balance,
    COALESCE(SUM(l.credits_cu), 0) + w.balance_cu AS opening_balance
FROM tenant_wallets w
LEFT JOIN billing_ledger l ON l.tenant_id = w.tenant_id
GROUP BY w.tenant_id, w.balance_cu
ORDER BY w.tenant_id;
```

---

## Production Notes & Security

* **Identity derivation:** The `demo` app reads `X-Tenant-Id`, `X-Actor-Id`, and `X-Plan-Tier` headers directly for local testing. In production, populate `TenantPrincipal` exclusively from verified JWT claims or trusted API gateway signatures—never raw client headers.
* **Dev-only credentials:** Passwords in `docker-compose.yml` and `application.yml` (`dev_password`, `worker_dev_password`, `postgres_password`, `admin`) are strictly for local Docker testing. Rotate and inject via a secrets manager before deploying anywhere shared.

---

## Roadmap

* Testcontainers integration test suite covering RLS enforcement, Redis Lua scripts, Kafka event deduplication, and `TurboFilter` re-entrancy guards
* Scheduled reconciliation job to detect and alert on drift between Redis wallets and PostgreSQL `tenant_wallets` / `billing_ledger`
* Additional observability verification and documentation around canonical wide request logs and per-tenant metrics
