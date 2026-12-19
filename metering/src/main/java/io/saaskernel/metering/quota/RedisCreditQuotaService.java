package io.saaskernel.metering.quota;

import io.saaskernel.observability.log.LogMarkers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

public class RedisCreditQuotaService {

    private static final Logger log = LoggerFactory.getLogger(RedisCreditQuotaService.class);

    private static final long ROLLBACK_TTL_SECONDS = 300L;
    private static final long RESERVATION_TTL_SECONDS = 86_400L;
    private static final long SETTLED_TTL_SECONDS = 3_600L;

    private final StringRedisTemplate redisTemplate;
    private final DefaultRedisScript<List> consumeScript;
    private final DefaultRedisScript<List> rollbackScript;
    private final DefaultRedisScript<List> reserveScript;
    private final DefaultRedisScript<List> refundScript;
    private final String keyPrefix;
    private final boolean failOpen;

    public RedisCreditQuotaService(StringRedisTemplate redisTemplate,
                                   String keyPrefix,
                                   boolean failOpen) {
        this.redisTemplate = redisTemplate;
        this.keyPrefix = (keyPrefix == null || keyPrefix.isBlank()) ? "credit:" : keyPrefix;
        this.failOpen = failOpen;
        this.consumeScript = loadScript("lua/credit_consume.lua");
        this.rollbackScript = loadScript("lua/credit_rollback.lua");
        this.reserveScript = loadScript("lua/credit_reserve.lua");
        this.refundScript = loadScript("lua/credit_refund.lua");
    }

    public CreditResult consume(String tenantId, long cost) {
        if (cost <= 0) {
            return new CreditResult(CreditOutcome.ALLOWED, -1, 0, false);
        }
        try {
            List<?> res = redisTemplate.execute(
                    consumeScript,
                    Collections.singletonList(walletKey(tenantId)),
                    String.valueOf(cost)
            );
            long code = toLong(res, 0);
            long balance = toLong(res, 1);
            return switch ((int) code) {
                case 1 -> new CreditResult(CreditOutcome.ALLOWED, balance, cost, false);
                case 0 -> new CreditResult(CreditOutcome.INSUFFICIENT_CREDITS, balance, 0, false);
                case -1 -> {
                    log.warn(LogMarkers.APP, "Credit wallet missing in Redis for tenant_id={}", tenantId);
                    yield new CreditResult(CreditOutcome.WALLET_MISSING, 0, 0, failOpen);
                }
                default -> throw new IllegalStateException("Unexpected credit_consume code: " + code);
            };
        } catch (Exception ex) {
            log.warn(LogMarkers.APP, "Redis credit check unavailable for tenant_id={} fail_open={}",
                    tenantId, failOpen, ex);
            return new CreditResult(CreditOutcome.UNAVAILABLE, -1, 0, failOpen);
        }
    }

    public CreditResult rollback(String tenantId, UUID eventId, long cost) {
        if (cost <= 0) {
            return new CreditResult(CreditOutcome.ALREADY_APPLIED, -1, 0, false);
        }
        try {
            List<?> res = redisTemplate.execute(
                    rollbackScript,
                    List.of(walletKey(tenantId), rollbackKey(tenantId, eventId)),
                    String.valueOf(cost),
                    String.valueOf(ROLLBACK_TTL_SECONDS)
            );
            long code = toLong(res, 0);
            long balance = toLong(res, 1);
            return switch ((int) code) {
                case 1 -> new CreditResult(CreditOutcome.ALLOWED, balance, cost, false);
                case 0 -> new CreditResult(CreditOutcome.ALREADY_APPLIED, balance, 0, false);
                case -1 -> new CreditResult(CreditOutcome.WALLET_MISSING, 0, 0, false);
                default -> throw new IllegalStateException("Unexpected credit_rollback code: " + code);
            };
        } catch (Exception ex) {
            log.error(LogMarkers.APP,
                    "Failed to rollback Redis credits for tenant_id={} event_id={} cost={}",
                    tenantId, eventId, cost, ex);
            return new CreditResult(CreditOutcome.UNAVAILABLE, -1, 0, false);
        }
    }

    public CreditResult reserve(String tenantId, String reservationId, long amount) {
        if (amount <= 0) {
            return new CreditResult(CreditOutcome.ALLOWED, -1, 0, false);
        }
        try {
            List<?> res = redisTemplate.execute(
                    reserveScript,
                    List.of(walletKey(tenantId), reservationKey(tenantId, reservationId)),
                    String.valueOf(amount),
                    String.valueOf(RESERVATION_TTL_SECONDS)
            );
            long code = toLong(res, 0);
            long balance = toLong(res, 1);
            long reserved = toLong(res, 2);
            return switch ((int) code) {
                case 1 -> new CreditResult(CreditOutcome.ALLOWED, balance, reserved, false);
                case 2 -> new CreditResult(CreditOutcome.ALREADY_APPLIED, balance, reserved, false);
                case 0 -> new CreditResult(CreditOutcome.INSUFFICIENT_CREDITS, balance, 0, false);
                case -1 -> new CreditResult(CreditOutcome.WALLET_MISSING, 0, 0, failOpen);
                default -> throw new IllegalStateException("Unexpected credit_reserve code: " + code);
            };
        } catch (Exception ex) {
            log.warn(LogMarkers.APP, "Redis reserve unavailable for tenant_id={} res_id={}",
                    tenantId, reservationId, ex);
            return new CreditResult(CreditOutcome.UNAVAILABLE, -1, 0, failOpen);
        }
    }

    public CreditResult settleAndRefund(String tenantId, String reservationId, long actualCost) {
        try {
            List<?> res = redisTemplate.execute(
                    refundScript,
                    List.of(walletKey(tenantId), reservationKey(tenantId, reservationId)),
                    String.valueOf(Math.max(0L, actualCost)),
                    String.valueOf(SETTLED_TTL_SECONDS)
            );
            long code = toLong(res, 0);
            long balance = toLong(res, 1);
            long refunded = toLong(res, 2);
            return switch ((int) code) {
                case 1 -> new CreditResult(CreditOutcome.ALLOWED, balance, refunded, false);
                case 2 -> new CreditResult(CreditOutcome.ALREADY_APPLIED, balance, 0, false);
                case -1 -> new CreditResult(CreditOutcome.RESERVATION_MISSING, balance, 0, false);
                case -2 -> {
                    log.warn(LogMarkers.APP,
                            "Reservation settled but wallet missing for tenant_id={} res_id={} refund={}",
                            tenantId, reservationId, refunded);
                    yield new CreditResult(CreditOutcome.WALLET_MISSING, 0, refunded, false);
                }
                default -> throw new IllegalStateException("Unexpected credit_refund code: " + code);
            };
        } catch (Exception ex) {
            log.error(LogMarkers.APP,
                    "Redis settle/refund failed for tenant_id={} res_id={} actual={}",
                    tenantId, reservationId, actualCost, ex);
            return new CreditResult(CreditOutcome.UNAVAILABLE, -1, 0, false);
        }
    }

    private String walletKey(String tenantId) {
        return keyPrefix + "wallet:{" + tenantId + "}";
    }

    private String reservationKey(String tenantId, String reservationId) {
        return keyPrefix + "res:{" + tenantId + "}:" + reservationId;
    }

    private String rollbackKey(String tenantId, UUID eventId) {
        return keyPrefix + "rb:{" + tenantId + "}:" + eventId;
    }

    private static DefaultRedisScript<List> loadScript(String path) {
        DefaultRedisScript<List> script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource(path));
        script.setResultType(List.class);
        return script;
    }

    private static long toLong(List<?> res, int index) {
        if (res == null || index >= res.size() || !(res.get(index) instanceof Number n)) {
            throw new IllegalStateException("Unexpected Redis Lua response: " + res);
        }
        return n.longValue();
    }
}