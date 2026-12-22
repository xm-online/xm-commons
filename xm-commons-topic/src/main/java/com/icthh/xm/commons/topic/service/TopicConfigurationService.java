package com.icthh.xm.commons.topic.service;

import com.icthh.xm.commons.config.client.api.AbstractMultiFileConfiguration;
import com.icthh.xm.commons.topic.domain.DynamicConsumer;
import com.icthh.xm.commons.topic.domain.TopicConfig;
import com.icthh.xm.commons.topic.domain.TopicConsumersSpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Topic consumers of a tenant, collected from topic-consumers.yml and topic-consumers/*.yml.
 */
@Component
public class TopicConfigurationService extends AbstractMultiFileConfiguration<TopicConsumersSpec>
    implements ApplicationListener<ApplicationReadyEvent> {

    private final AtomicBoolean applicationReady = new AtomicBoolean(false);

    private final TopicDynamicConsumerConfiguration topicDynamicConsumerConfiguration;

    public TopicConfigurationService(@Value("${spring.application.name}") String appName,
                                     TopicDynamicConsumerConfiguration topicDynamicConsumerConfiguration) {
        super(TopicConsumersSpec.class, "/config/tenants/{tenant}/" + appName + "/topic-consumers");
        this.topicDynamicConsumerConfiguration = topicDynamicConsumerConfiguration;
    }

    @Override
    public void onApplicationEvent(ApplicationReadyEvent event) {
        applicationReady.set(true);
        getTenantTopicConsumers().keySet().forEach(
            topicDynamicConsumerConfiguration::sendRefreshDynamicConsumersEvent
        );
    }

    public Map<String, List<DynamicConsumer>> getTenantTopicConsumers() {
        return topicDynamicConsumerConfiguration.getTenantTopicConsumers();
    }

    @Override
    protected void onTenantSpecsChanged(String tenantKey, List<TopicConsumersSpec> specs) {
        if (specs.isEmpty()) {
            topicDynamicConsumerConfiguration.remove(tenantKey);
        } else {
            topicDynamicConsumerConfiguration.refreshConfig(mergeTopics(specs), tenantKey);
        }

        if (applicationReady.get()) {
            topicDynamicConsumerConfiguration.sendRefreshDynamicConsumersEvent(tenantKey);
        }
    }

    @Override
    protected boolean isLastValidSpecKept() {
        return true;
    }

    /**
     * A consumer is identified by the topic config key: the last config with the same key is used.
     */
    private List<TopicConfig> mergeTopics(List<TopicConsumersSpec> specs) {
        Map<String, TopicConfig> topicsByKey = new LinkedHashMap<>();
        specs.forEach(spec -> spec.getTopics().forEach(topic -> topicsByKey.put(topic.getKey(), topic)));
        return List.copyOf(topicsByKey.values());
    }
}
