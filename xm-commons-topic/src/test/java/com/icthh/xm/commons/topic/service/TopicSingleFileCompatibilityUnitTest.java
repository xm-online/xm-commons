package com.icthh.xm.commons.topic.service;

import com.icthh.xm.commons.topic.domain.DynamicConsumer;
import com.icthh.xm.commons.topic.message.MessageHandler;
import lombok.SneakyThrows;
import org.apache.commons.io.IOUtils;
import org.junit.Before;
import org.junit.Test;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;

/**
 * A tenant with the only file topic-consumers.yml has the same consumers as before topic-consumers/*.yml was supported.
 * Files *.expected.json were recorded on version 5.1.4, do not regenerate them from the current code.
 */
public class TopicSingleFileCompatibilityUnitTest {

    private static final String PATH = "/config/tenants/TEST/some-ms/topic-consumers.yml";
    private static final List<String> SAMPLES = List.of("all-fields", "several-topics", "no-topics");

    private final JsonMapper jsonMapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();
    private TopicConfigurationService service;

    @Before
    public void setUp() {
        service = new TopicConfigurationService("some-ms",
            new TopicDynamicConsumerConfiguration(mock(ApplicationEventPublisher.class), mock(MessageHandler.class)));
    }

    @Test
    public void shouldCreateSameConsumers() {
        SAMPLES.forEach(sample -> {
            refresh(read(sample + ".yml"));
            assertConsumers(sample);
        });
    }

    @Test
    public void shouldKeepConsumersWhenFileIsBroken() {
        for (String broken : List.of("topics: [", "--- \n")) {
            refresh(read("all-fields.yml"));
            refresh(broken);
            assertConsumers("all-fields");
        }
    }

    @Test
    public void shouldRemoveAndRestoreConsumers() {
        for (String removed : new String[]{null, ""}) {
            refresh(read("all-fields.yml"));
            assertConsumers("all-fields");

            refresh(removed);
            assertEquals(List.of(), consumers());
        }
        refresh(read("several-topics.yml"));
        assertConsumers("several-topics");
    }

    private void refresh(String content) {
        service.onRefresh(PATH, content);
        service.refreshFinished(List.of(PATH));
    }

    private void assertConsumers(String sample) {
        assertEquals(sample, read(sample + ".expected.json").strip(), jsonMapper.writeValueAsString(consumers()));
    }

    private List<?> consumers() {
        return service.getTenantTopicConsumers().getOrDefault("TEST", List.of()).stream()
            .map(DynamicConsumer::getConfig)
            .toList();
    }

    @SneakyThrows
    private String read(String name) {
        return IOUtils.resourceToString("/compatibility/" + name, StandardCharsets.UTF_8);
    }
}
