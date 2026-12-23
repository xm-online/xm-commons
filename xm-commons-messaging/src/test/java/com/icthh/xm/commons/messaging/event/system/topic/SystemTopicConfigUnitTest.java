package com.icthh.xm.commons.messaging.event.system.topic;

import com.icthh.xm.commons.messaging.event.system.SystemEvent;
import com.icthh.xm.commons.tenant.TenantContextHolder;
import com.icthh.xm.commons.tenant.internal.DefaultTenantContextHolder;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public class SystemTopicConfigUnitTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(TestConfig.class, SystemTopicConfig.class);

    @Test
    public void consumerIsNotCreatedWithoutHandlers() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(SystemTopicEventConsumer.class).hasHandlers()).isFalse();

            SystemTopicListener listener = context.getBean(SystemTopicListener.class);
            listener.onApplicationEvent(null);

            assertThat(ReflectionTestUtils.getField(listener, "container")).isNull();
        });
    }

    @Test
    public void handlerBeansAreCollected() {
        runner.withBean("first", TestHandler.class).withBean("second", TestHandler.class).run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(SystemTopicListener.class);
            assertThat(ReflectionTestUtils.getField(context.getBean(SystemTopicEventConsumer.class), "handlers"))
                .asInstanceOf(InstanceOfAssertFactories.LIST)
                .containsExactlyInAnyOrder(context.getBean("first"), context.getBean("second"));
        });
    }

    @Test
    public void noListenerWhenKafkaIsDisabled() {
        runner.withBean(TestHandler.class).withPropertyValues("application.kafka-enabled=false")
            .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(SystemTopicListener.class));
    }

    @Test
    public void metadataMaxAgeIsOptional() {
        runner.run(context -> assertThat(
            ReflectionTestUtils.getField(context.getBean(SystemTopicListener.class), "metadataMaxAge")).isNull());
        runner.withPropertyValues("application.kafka-metadata-max-age=60000").run(context -> assertThat(
            ReflectionTestUtils.getField(context.getBean(SystemTopicListener.class), "metadataMaxAge")).isEqualTo(60000));
    }

    @Test
    public void consumerFactoryIsRequiredOnlyWithHandlers() {
        ApplicationContextRunner noFactoryRunner = new ApplicationContextRunner()
            .withBean(TenantContextHolder.class, DefaultTenantContextHolder::new)
            .withUserConfiguration(SystemTopicConfig.class);

        noFactoryRunner.run(context -> assertThat(context).hasNotFailed().hasSingleBean(SystemTopicListener.class));
        noFactoryRunner.withBean(TestHandler.class).run(context -> assertThat(context).hasFailed());
    }

    static class TestHandler implements SystemTopicEventHandler {

        @Override
        public boolean supports(String eventType) {
            return true;
        }

        @Override
        public void execute(SystemEvent event) {
        }
    }

    @Configuration
    static class TestConfig {

        @Bean
        TenantContextHolder tenantContextHolder() {
            return new DefaultTenantContextHolder();
        }

        @Bean
        ConsumerFactory<String, String> consumerFactory() {
            return new DefaultKafkaConsumerFactory<>(Map.of(), new StringDeserializer(), new StringDeserializer());
        }
    }

}
