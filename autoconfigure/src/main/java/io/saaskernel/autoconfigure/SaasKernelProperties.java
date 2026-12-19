package io.saaskernel.autoconfigure;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "saas.kernel")
public class SaasKernelProperties {

    private final Tenancy tenancy = new Tenancy();
    private final Observability observability = new Observability();
    private final Containment containment = new Containment();
    private final Metering metering = new Metering();

    public Tenancy getTenancy() { return tenancy; }
    public Observability getObservability() { return observability; }
    public Containment getContainment() { return containment; }
    public Metering getMetering() { return metering; }

    public static class Tenancy {
        private boolean enabled = true;
        private boolean wrapDatasource = true;
        private String datasourceBeanName = "dataSource";

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public boolean isWrapDatasource() { return wrapDatasource; }
        public void setWrapDatasource(boolean wrapDatasource) { this.wrapDatasource = wrapDatasource; }
        public String getDatasourceBeanName() { return datasourceBeanName; }
        public void setDatasourceBeanName(String datasourceBeanName) { this.datasourceBeanName = datasourceBeanName; }
    }

    public static class Observability {
        private boolean enabled = true;
        private long slowThresholdMs = 1000L;
        private final DynamicDebug dynamicDebug = new DynamicDebug();

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public long getSlowThresholdMs() { return slowThresholdMs; }
        public void setSlowThresholdMs(long slowThresholdMs) { this.slowThresholdMs = slowThresholdMs; }
        public DynamicDebug getDynamicDebug() { return dynamicDebug; }
    }

    public static class DynamicDebug {
        private boolean enabled = false;
        private String keyPrefix = "debug:tenant:";

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getKeyPrefix() { return keyPrefix; }
        public void setKeyPrefix(String keyPrefix) { this.keyPrefix = keyPrefix; }
    }

    public static class Containment {
        private boolean enabled = true;
        private String keyPrefix = "rl:";
        private boolean failOpen = true;
        private int bucketCapacity = 100;
        private double refillPerSecond = 50.0;
        private int maxConcurrency = 20;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getKeyPrefix() { return keyPrefix; }
        public void setKeyPrefix(String keyPrefix) { this.keyPrefix = keyPrefix; }
        public boolean isFailOpen() { return failOpen; }
        public void setFailOpen(boolean failOpen) { this.failOpen = failOpen; }
        public int getBucketCapacity() { return bucketCapacity; }
        public void setBucketCapacity(int bucketCapacity) { this.bucketCapacity = bucketCapacity; }
        public double getRefillPerSecond() { return refillPerSecond; }
        public void setRefillPerSecond(double refillPerSecond) { this.refillPerSecond = refillPerSecond; }
        public int getMaxConcurrency() { return maxConcurrency; }
        public void setMaxConcurrency(int maxConcurrency) { this.maxConcurrency = maxConcurrency; }
    }

    public static class Metering {
        private boolean enabled = true;
        private String keyPrefix = "credit:";
        private boolean failOpen = false;
        private String kafkaTopic = "saas.usage.events";
        private String pricingVersion = "v1.0";
        private long defaultCostPerRequest = 1L;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getKeyPrefix() { return keyPrefix; }
        public void setKeyPrefix(String keyPrefix) { this.keyPrefix = keyPrefix; }
        public boolean isFailOpen() { return failOpen; }
        public void setFailOpen(boolean failOpen) { this.failOpen = failOpen; }
        public String getKafkaTopic() { return kafkaTopic; }
        public void setKafkaTopic(String kafkaTopic) { this.kafkaTopic = kafkaTopic; }
        public String getPricingVersion() { return pricingVersion; }
        public void setPricingVersion(String pricingVersion) { this.pricingVersion = pricingVersion; }
        public long getDefaultCostPerRequest() { return defaultCostPerRequest; }
        public void setDefaultCostPerRequest(long defaultCostPerRequest) { this.defaultCostPerRequest = defaultCostPerRequest; }
    }
}