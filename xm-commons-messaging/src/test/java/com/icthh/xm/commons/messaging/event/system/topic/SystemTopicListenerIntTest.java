package com.icthh.xm.commons.messaging.event.system.topic;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.mock;

public class SystemTopicListenerIntTest {

    private static final String TOPIC = "system_topic";
    private static final EmbeddedKafkaBroker BROKER = new EmbeddedKafkaKraftBroker(1, 1, TOPIC);

    private static DefaultKafkaProducerFactory<String, String> producerFactory;
    private static KafkaTemplate<String, String> template;

    private final List<SystemTopicListener> listeners = new ArrayList<>();

    @BeforeClass
    public static void startBroker() {
        BROKER.afterPropertiesSet();
        producerFactory = new DefaultKafkaProducerFactory<>(KafkaTestUtils.producerProps(BROKER),
            new StringSerializer(), new StringSerializer());
        template = new KafkaTemplate<>(producerFactory);
    }

    @AfterClass
    public static void stopBroker() {
        producerFactory.destroy();
        BROKER.destroy();
    }

    @After
    public void stopListeners() {
        listeners.forEach(SystemTopicListener::stopSystemTopicConsumer);
    }

    @Test
    public void everyReplicaGetsEventAndOldEventsAreNotReplayed() throws Exception {
        send("OLD");
        BlockingQueue<String> replica1 = startReplica();
        BlockingQueue<String> replica2 = startReplica();

        send("NEW");

        assertEquals("NEW", replica1.poll(20, TimeUnit.SECONDS));
        assertEquals("NEW", replica2.poll(20, TimeUnit.SECONDS));
        assertNull(replica1.poll(1, TimeUnit.SECONDS));
        assertNull(replica2.poll(1, TimeUnit.SECONDS));
    }

    @Test
    public void failedEventDoesNotStopNextEvent() throws Exception {
        BlockingQueue<String> replica = startReplica();

        send("BAD");
        send("NEXT");

        assertEquals("NEXT", replica.poll(20, TimeUnit.SECONDS));
    }

    @Test
    public void metadataMaxAgeIsSetOnlyWhenConfigured() {
        startReplica(null);
        startReplica(60000);

        assertNull(consumerProperty(listeners.get(0), ConsumerConfig.METADATA_MAX_AGE_CONFIG));
        assertEquals(60000, consumerProperty(listeners.get(1), ConsumerConfig.METADATA_MAX_AGE_CONFIG));
    }

    private static Object consumerProperty(SystemTopicListener listener, String name) {
        Object container = ReflectionTestUtils.getField(listener, "container");
        return ((ConsumerFactory<?, ?>) ReflectionTestUtils.getField(container, "consumerFactory"))
            .getConfigurationProperties().get(name);
    }

    private BlockingQueue<String> startReplica() {
        return startReplica(null);
    }

    private BlockingQueue<String> startReplica(Integer metadataMaxAge) {
        BlockingQueue<String> consumed = new LinkedBlockingQueue<>();
        // the same group and earliest offset, as a service could configure them: the listener must override both
        Map<String, Object> props = Map.of(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, BROKER.getBrokersAsString(),
            ConsumerConfig.GROUP_ID_CONFIG, "entity",
            ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        SystemTopicListener listener = new SystemTopicListener(TOPIC, metadataMaxAge,
            new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(), new StringDeserializer()),
            new SystemTopicEventConsumer(List.of(mock(SystemTopicEventHandler.class)), null) {
                @Override
                public void consumeEvent(ConsumerRecord<String, String> message) {
                    if ("BAD".equals(message.value())) {
                        throw new ClassCastException("test");
                    }
                    consumed.add(message.value());
                }
            });
        listeners.add(listener);
        listener.onApplicationEvent(null);
        ContainerTestUtils.waitForAssignment(ReflectionTestUtils.getField(listener, "container"), 1);
        return consumed;
    }

    private static void send(String value) throws Exception {
        template.send(TOPIC, value).get(20, TimeUnit.SECONDS);
    }

}
