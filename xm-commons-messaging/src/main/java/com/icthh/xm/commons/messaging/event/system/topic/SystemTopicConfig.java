package com.icthh.xm.commons.messaging.event.system.topic;

import com.icthh.xm.commons.tenant.TenantContextHolder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.ConsumerFactory;

/**
 * Listens to the system topic when the service has at least one {@link SystemTopicAbstractHandler} bean.
 */
@Configuration
@ConditionalOnExpression("${application.kafka-enabled:true}")
public class SystemTopicConfig {

    @Bean
    public SystemTopicEventConsumer systemTopicEventConsumer(ObjectProvider<SystemTopicAbstractHandler> handlers,
                                                             TenantContextHolder tenantContextHolder) {
        return new SystemTopicEventConsumer(handlers.orderedStream().toList(), tenantContextHolder);
    }

    @Bean
    public SystemTopicListener systemTopicListener(
        @Value("${application.kafka-system-topic:system_topic}") String topic,
        ConsumerFactory<String, String> consumerFactory,
        SystemTopicEventConsumer systemTopicEventConsumer) {
        return new SystemTopicListener(topic, consumerFactory, systemTopicEventConsumer);
    }

}
