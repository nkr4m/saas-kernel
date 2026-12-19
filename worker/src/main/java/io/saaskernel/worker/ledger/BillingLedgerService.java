package io.saaskernel.worker.ledger;

import io.saaskernel.core.id.UuidV7;
import io.saaskernel.core.metering.UsageEvent;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Service
public class BillingLedgerService {

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;

    public BillingLedgerService(JdbcClient jdbc, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.tx = tx;
    }

    /**
     * Inserts the usage event and updates tenant_wallets atomically.
     *
     * @return true if newly recorded, false if skipped as a duplicate event_id
     */
    public boolean recordUsageEvent(UsageEvent event) {
        Boolean inserted = tx.execute(status -> {
            // Transaction-local scope satisfies RLS on both tables and is safe with transaction poolers
            jdbc.sql("SELECT set_config('app.current_tenant', :tenantId, true)")
                    .param("tenantId", event.tenantId())
                    .query(String.class)
                    .single();

            OffsetDateTime occurredAt = OffsetDateTime.ofInstant(event.occurredAt(), ZoneOffset.UTC);
            Short httpStatus = event.httpStatus() > 0 ? (short) event.httpStatus() : null;

            int rows = jdbc.sql("""
                    INSERT INTO billing_ledger (
                        id, event_id, tenant_id, actor_id, trace_id,
                        operation, entry_type, credits_cu, pricing_version,
                        http_status, occurred_at
                    )
                    VALUES (
                        :id, :eventId, :tenantId, :actorId, :traceId,
                        :operation, :entryType, :creditsCu, :pricingVersion,
                        :httpStatus, :occurredAt
                    )
                    ON CONFLICT (event_id) DO NOTHING
                    """)
                    .param("id", UuidV7.generate())
                    .param("eventId", event.eventId())
                    .param("tenantId", event.tenantId())
                    .param("actorId", event.actorId())
                    .param("traceId", event.traceId(), Types.VARCHAR)
                    .param("operation", event.operation())
                    .param("entryType", event.entryType().name())
                    .param("creditsCu", event.creditsCu())
                    .param("pricingVersion", event.pricingVersion())
                    .param("httpStatus", httpStatus, Types.SMALLINT)
                    .param("occurredAt", occurredAt)
                    .update();

            if (rows == 0) {
                return false;
            }

            long walletDelta = Math.negateExact(event.creditsCu());
            jdbc.sql("""
                    INSERT INTO tenant_wallets (tenant_id, balance_cu, last_ledger_at, updated_at)
                    VALUES (:tenantId, :walletDelta, :occurredAt, now())
                    ON CONFLICT (tenant_id) DO UPDATE
                    SET balance_cu = tenant_wallets.balance_cu + EXCLUDED.balance_cu,
                        last_ledger_at = GREATEST(
                            COALESCE(tenant_wallets.last_ledger_at, EXCLUDED.last_ledger_at),
                            EXCLUDED.last_ledger_at
                        ),
                        updated_at = now()
                    """)
                    .param("tenantId", event.tenantId())
                    .param("walletDelta", walletDelta)
                    .param("occurredAt", occurredAt)
                    .update();

            return true;
        });

        return Boolean.TRUE.equals(inserted);
    }
}