package io.saaskernel.autoconfigure;

import io.saaskernel.tenancy.async.TenantTaskDecorator;
import io.saaskernel.tenancy.persistence.TenantAwareDataSource;
import io.saaskernel.tenancy.web.TenantFilter;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.core.task.TaskDecorator;

import javax.sql.DataSource;

@AutoConfiguration(after = DataSourceAutoConfiguration.class)
@ConditionalOnClass(TenantFilter.class)
@ConditionalOnProperty(prefix = "saas.kernel.tenancy", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(SaasKernelProperties.class)
public class SaasTenancyAutoConfiguration {

    public static final int TENANT_FILTER_ORDER = Ordered.HIGHEST_PRECEDENCE + 20;

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnMissingBean(TenantFilter.class)
    public TenantFilter tenantFilter() {
        return new TenantFilter();
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnBean(TenantFilter.class)
    @ConditionalOnMissingBean(name = "tenantFilterRegistration")
    public FilterRegistrationBean<TenantFilter> tenantFilterRegistration(TenantFilter filter) {
        FilterRegistrationBean<TenantFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(TENANT_FILTER_ORDER);
        registration.addUrlPatterns("/*");
        return registration;
    }

    @Bean
    @ConditionalOnClass(TenantTaskDecorator.class)
    @ConditionalOnMissingBean(TaskDecorator.class)
    public TaskDecorator tenantTaskDecorator() {
        return new TenantTaskDecorator();
    }

    @Bean
    @ConditionalOnClass({DataSource.class, TenantAwareDataSource.class})
    @ConditionalOnProperty(prefix = "saas.kernel.tenancy", name = "wrap-datasource", havingValue = "true", matchIfMissing = true)
    static BeanPostProcessor tenantDataSourceWrapperPostProcessor(Environment environment) {
        String targetBean = environment.getProperty("saas.kernel.tenancy.datasource-bean-name", "dataSource");
        boolean wrapAll = "*".equals(targetBean);
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof DataSource ds
                        && !(bean instanceof TenantAwareDataSource)
                        && (wrapAll || targetBean.equals(beanName))) {
                    return new TenantAwareDataSource(ds);
                }
                return bean;
            }
        };
    }
}