package com.icthh.xm.commons.messaging.event.system.topic;

import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.MessageListener;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Listens to the system topic. The consumer group is unique for each instance, so every replica gets every event
 * published after its consumer is assigned to the topic. An event published during the start can be missed.
 */
@Slf4j
@RequiredArgsConstructor
public class SystemTopicListener implements ApplicationListener<ApplicationReadyEvent> {

    private final String topic;
    private final Integer metadataMaxAge;
    private final ConsumerFactory<String, String> consumerFactory;
    private final SystemTopicEventConsumer eventConsumer;

    private ConcurrentMessageListenerContainer<String, String> container;

    @Override
    public void onApplicationEvent(ApplicationReadyEvent event) {
        if (eventConsumer.hasHandlers()) {
            createSystemTopicConsumer();
        }
    }

    private void createSystemTopicConsumer() {
        log.info("Creating kafka consumer for topic {}", topic);
        ContainerProperties containerProps = new ContainerProperties(topic);
        containerProps.setObservationEnabled(true);

        Map<String, Object> props = new HashMap<>(consumerFactory.getConfigurationProperties());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, UUID.randomUUID().toString());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "latest");
        if (metadataMaxAge != null) {
            props.put(ConsumerConfig.METADATA_MAX_AGE_CONFIG, metadataMaxAge);
        }
        ConsumerFactory<String, String> factory = new DefaultKafkaConsumerFactory<>(props,
            new StringDeserializer(), new StringDeserializer());

        container = new ConcurrentMessageListenerContainer<>(factory, containerProps);
        container.setupMessageListener((MessageListener<String, String>) eventConsumer::consumeEvent);
        container.start();
        log.info("Successfully created kafka consumer for topic {}", topic);
    }

    @PreDestroy
    public void stopSystemTopicConsumer() {
        if (container != null) {
            container.stop();
        }
    }

}
