package io.saaskernel.autoconfigure;

import io.saaskernel.containment.bulkhead.TenantBulkheadRegistry;
import io.saaskernel.containment.ratelimit.CostResolver;
import io.saaskernel.containment.ratelimit.RedisTokenBucketRateLimiter;
import io.saaskernel.containment.web.ContainmentFilter;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.data.redis.core.StringRedisTemplate;

@AutoConfiguration(after = {
        RedisAutoConfiguration.class,
        SaasObservabilityAutoConfiguration.class,
        SaasTenancyAutoConfiguration.class
})
@ConditionalOnClass({ContainmentFilter.class, StringRedisTemplate.class})
@ConditionalOnBean(StringRedisTemplate.class)
@ConditionalOnProperty(prefix = "saas.kernel.containment", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(SaasKernelProperties.class)
public class SaasContainmentAutoConfiguration {

    public static final int CONTAINMENT_FILTER_ORDER = Ordered.HIGHEST_PRECEDENCE + 30;

    @Bean
    @ConditionalOnMissingBean(TenantBulkheadRegistry.class)
    public TenantBulkheadRegistry tenantBulkheadRegistry() {
        return new TenantBulkheadRegistry();
    }

    @Bean
    @ConditionalOnMissingBean(CostResolver.class)
    public CostResolver defaultCostResolver() {
        return request -> 1;
    }

    @Bean
    @ConditionalOnMissingBean(RedisTokenBucketRateLimiter.class)
    public RedisTokenBucketRateLimiter redisTokenBucketRateLimiter(StringRedisTemplate redisTemplate,
                                                                   SaasKernelProperties props) {
        SaasKernelProperties.Containment cfg = props.getContainment();
        return new RedisTokenBucketRateLimiter(redisTemplate, cfg.getKeyPrefix(), cfg.isFailOpen());
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnMissingBean(ContainmentFilter.class)
    public ContainmentFilter containmentFilter(RedisTokenBucketRateLimiter rateLimiter,
                                               TenantBulkheadRegistry bulkheadRegistry,
                                               CostResolver costResolver,
                                               SaasKernelProperties props) {
        SaasKernelProperties.Containment cfg = props.getContainment();
        return new ContainmentFilter(
                rateLimiter,
                bulkheadRegistry,
                costResolver,
                cfg.getBucketCapacity(),
                cfg.getRefillPerSecond(),
                cfg.getMaxConcurrency()
        );
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnBean(ContainmentFilter.class)
    @ConditionalOnMissingBean(name = "containmentFilterRegistration")
    public FilterRegistrationBean<ContainmentFilter> containmentFilterRegistration(ContainmentFilter filter) {
        FilterRegistrationBean<ContainmentFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(CONTAINMENT_FILTER_ORDER);
        registration.addUrlPatterns("/*");
        return registration;
    }
}