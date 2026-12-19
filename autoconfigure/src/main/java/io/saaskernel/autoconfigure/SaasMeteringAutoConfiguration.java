package io.saaskernel.autoconfigure;

import io.saaskernel.core.metering.CostCalculator;
import io.saaskernel.core.metering.UsageEvent;
import io.saaskernel.metering.interceptor.MeteringInterceptor;
import io.saaskernel.metering.publisher.UsageEventPublisher;
import io.saaskernel.metering.quota.RedisCreditQuotaService;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.HashMap;
import java.util.Map;

@AutoConfiguration(after = {
        RedisAutoConfiguration.class,
        KafkaAutoConfiguration.class,
        WebMvcAutoConfiguration.class,
        SaasObservabilityAutoConfiguration.class
})
@ConditionalOnClass({MeteringInterceptor.class, StringRedisTemplate.class, KafkaTemplate.class})
@ConditionalOnBean({StringRedisTemplate.class, KafkaProperties.class})
@ConditionalOnProperty(prefix = "saas.kernel.metering", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(SaasKernelProperties.class)
public class SaasMeteringAutoConfiguration {

    @Bean(name = "usageEventKafkaTemplate")
    @ConditionalOnMissingBean(name = "usageEventKafkaTemplate")
    public KafkaTemplate<String, UsageEvent> usageEventKafkaTemplate(KafkaProperties kafkaProperties,
                                                                     ObjectProvider<SslBundles> sslBundles) {
        Map<String, Object> props = new HashMap<>(
                kafkaProperties.buildProducerProperties(sslBundles.getIfAvailable()));
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class);
        props.put(JsonSerializer.ADD_TYPE_INFO_HEADERS, false);
        props.putIfAbsent(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        props.putIfAbsent(ProducerConfig.ACKS_CONFIG, "all");

        return new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(props));
    }

    @Bean
    @ConditionalOnMissingBean(RedisCreditQuotaService.class)
    public RedisCreditQuotaService redisCreditQuotaService(StringRedisTemplate redisTemplate,
                                                           SaasKernelProperties props) {
        SaasKernelProperties.Metering cfg = props.getMetering();
        return new RedisCreditQuotaService(redisTemplate, cfg.getKeyPrefix(), cfg.isFailOpen());
    }

    @Bean
    @ConditionalOnMissingBean(UsageEventPublisher.class)
    public UsageEventPublisher usageEventPublisher(
            @Qualifier("usageEventKafkaTemplate") KafkaTemplate<String, UsageEvent> usageEventKafkaTemplate,
            SaasKernelProperties props) {
        return new UsageEventPublisher(usageEventKafkaTemplate, props.getMetering().getKafkaTopic());
    }

    @Bean
    @ConditionalOnMissingBean(CostCalculator.class)
    public CostCalculator defaultCostCalculator(SaasKernelProperties props) {
        long defaultCost = props.getMetering().getDefaultCostPerRequest();
        return (method, routePattern, planTier) -> {
            if (routePattern != null && (routePattern.startsWith("/actuator") || "/error".equals(routePattern))) {
                return 0L;
            }
            return defaultCost;
        };
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnMissingBean(MeteringInterceptor.class)
    public MeteringInterceptor meteringInterceptor(RedisCreditQuotaService quotaService,
                                                   UsageEventPublisher publisher,
                                                   CostCalculator costCalculator,
                                                   SaasKernelProperties props) {
        return new MeteringInterceptor(
                quotaService,
                publisher,
                costCalculator,
                props.getMetering().getPricingVersion()
        );
    }

    @Bean
    @ConditionalOnClass(WebMvcConfigurer.class)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnBean(MeteringInterceptor.class)
    public WebMvcConfigurer meteringInterceptorConfigurer(MeteringInterceptor meteringInterceptor) {
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(meteringInterceptor)
                        .addPathPatterns("/**")
                        .excludePathPatterns("/actuator/**", "/error");
            }
        };
    }
}