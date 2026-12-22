package com.icthh.xm.commons.topic.service;

import com.icthh.xm.commons.config.client.api.AbstractMultiFileConfiguration;
import com.icthh.xm.commons.topic.domain.DynamicConsumer;
import com.icthh.xm.commons.topic.domain.TopicConfig;
import com.icthh.xm.commons.topic.domain.TopicConsumersSpec;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Topic consumers of a tenant, collected from topic-consumers.yml and topic-consumers/*.yml.
 */
@Slf4j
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
            topicDynamicConsumerConfiguration.refreshConfig(mergeTopics(tenantKey, specs), tenantKey);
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
     * A consumer is identified by the topic config key, so a key that is already used by a previous file is skipped:
     * otherwise two configs would replace each other, with a consumer restart, on every refresh.
     */
    private List<TopicConfig> mergeTopics(String tenantKey, List<TopicConsumersSpec> specs) {
        List<TopicConfig> topics = new ArrayList<>();
        Set<String> usedKeys = new HashSet<>();
        for (TopicConsumersSpec spec : specs) {
            List<TopicConfig> fileTopics = spec.getTopics() == null ? List.of() : spec.getTopics();
            fileTopics.stream()
                .filter(topic -> !isKeyUsed(tenantKey, topic, usedKeys))
                .forEach(topics::add);
            fileTopics.stream().map(TopicConfig::getKey).forEach(usedKeys::add);
        }
        return topics;
    }

    private boolean isKeyUsed(String tenantKey, TopicConfig topic, Set<String> usedKeys) {
        boolean used = usedKeys.contains(topic.getKey());
        if (used) {
            log.error("[{}] Skip topic config, its key is already used in another file: [{}]", tenantKey, topic);
        }
        return used;
    }
}
