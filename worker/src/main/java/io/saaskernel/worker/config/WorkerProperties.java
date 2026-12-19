package io.saaskernel.worker.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "saas.worker")
public class WorkerProperties {

    private String topic = "saas.usage.events";
    private String dltTopic = "saas.usage.events.dlt";
    private String groupId = "saas-billing-worker";
    private int concurrency = 3;
    private int partitions = 3;
    private long retryBackoffMs = 1000L;
    private long maxRetryAttempts = 3L;

    public String getTopic() { return topic; }
    public void setTopic(String topic) { this.topic = topic; }
    public String getDltTopic() { return dltTopic; }
    public void setDltTopic(String dltTopic) { this.dltTopic = dltTopic; }
    public String getGroupId() { return groupId; }
    public void setGroupId(String groupId) { this.groupId = groupId; }
    public int getConcurrency() { return concurrency; }
    public void setConcurrency(int concurrency) { this.concurrency = concurrency; }
    public int getPartitions() { return partitions; }
    public void setPartitions(int partitions) { this.partitions = partitions; }
    public long getRetryBackoffMs() { return retryBackoffMs; }
    public void setRetryBackoffMs(long retryBackoffMs) { this.retryBackoffMs = retryBackoffMs; }
    public long getMaxRetryAttempts() { return maxRetryAttempts; }
    public void setMaxRetryAttempts(long maxRetryAttempts) { this.maxRetryAttempts = maxRetryAttempts; }
}