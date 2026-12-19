package io.saaskernel.autoconfigure;

import ch.qos.logback.classic.LoggerContext;
import io.saaskernel.observability.filter.DynamicPerTenantDebugTurboFilter;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

@AutoConfiguration(afterName = "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration")
@ConditionalOnProperty(
        prefix = "saas.kernel.observability",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class SaasObservabilityAutoConfiguration {

    // -----------------------------------------------------------------------
    // KEEP YOUR EXISTING BEANS HERE (e.g., CanonicalLogFilter registration,
    // @EnableConfigurationProperties, slow-threshold-ms wiring, etc.)
    // -----------------------------------------------------------------------

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(StringRedisTemplate.class)
    @ConditionalOnProperty(
            prefix = "saas.kernel.observability.dynamic-debug",
            name = "enabled",
            havingValue = "true"
    )
    static class DynamicDebugRedisConfiguration {

        @Bean
        @ConditionalOnBean(StringRedisTemplate.class)
        AutoCloseable registerDynamicTenantDebugFilter(
                StringRedisTemplate redisTemplate,
                @Value("${saas.kernel.observability.dynamic-debug.key-prefix:debug:tenant:}") String keyPrefix,
                @Value("${saas.kernel.observability.dynamic-debug.cache-ttl:10s}") Duration cacheTtl) {
            if (!(LoggerFactory.getILoggerFactory() instanceof LoggerContext loggerContext)) {
                return () -> {};
            }

            String effectivePrefix = keyPrefix == null ? "" : keyPrefix;
            DynamicPerTenantDebugTurboFilter filter = new DynamicPerTenantDebugTurboFilter(
                    tenantId -> Boolean.TRUE.equals(redisTemplate.hasKey(effectivePrefix + tenantId)),
                    cacheTtl
            );
            filter.setContext(loggerContext);
            filter.setName("saas-dynamic-tenant-debug");

            loggerContext.getTurboFilterList()
                    .removeIf(DynamicPerTenantDebugTurboFilter.class::isInstance);
            filter.start();
            loggerContext.addTurboFilter(filter);

            return () -> {
                loggerContext.getTurboFilterList().remove(filter);
                filter.stop();
            };
        }
    }
}