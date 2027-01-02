package com.icthh.xm.commons.topic.service;

import com.icthh.xm.commons.topic.domain.DynamicConsumer;
import com.icthh.xm.commons.tenant.YamlMapperUtils;
import com.icthh.xm.commons.topic.domain.TopicConsumersSpec;
import com.icthh.xm.commons.topic.message.MessageHandler;
import lombok.SneakyThrows;
import org.apache.commons.io.IOUtils;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;

import java.nio.charset.Charset;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

@RunWith(MockitoJUnitRunner.class)
public class TopicConfigurationServiceUnitTest {

    private static final String UPDATE_KEY = "/config/tenants/test/some-ms/topic-consumers.yml";
    private static final String FOLDER = "/config/tenants/test/some-ms/topic-consumers/";
    private static final String TENANT_KEY = "test";
    private static final String APP_NAME = "some-ms";
    private static final String CONFIG_1 = "topic-consumers-1.yml";

    private TopicConfigurationService topicConfigurationService;
    private TopicDynamicConsumerConfiguration topicDynamicConsumerConfiguration;

    @Mock
    private DynamicConsumerConfigurationService dynamicConsumerConfigurationService;
    @Mock
    private MessageHandler messageHandler;
    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @Before
    public void setUp() {
        topicDynamicConsumerConfiguration = spy(new TopicDynamicConsumerConfiguration(applicationEventPublisher, messageHandler));
        topicConfigurationService = spy(new TopicConfigurationService(APP_NAME, topicDynamicConsumerConfiguration));
    }

    @Test
    public void testOnRefresh() {
        topicConfigurationService.onApplicationEvent(mock(ApplicationReadyEvent.class));

        String content = readConfig(CONFIG_1);
        TopicConsumersSpec topicConsumerSpec = getTopicConsumerSpec(content);

        refresh(UPDATE_KEY, content);

        Map<String, List<DynamicConsumer>> topicConsumers = topicConfigurationService.getTenantTopicConsumers();
        List<DynamicConsumer> dynamicConsumers = topicConsumers.get(TENANT_KEY);
        dynamicConsumers.forEach(dynamicConsumer -> assertTrue(topicConsumerSpec.getTopics().stream().anyMatch(topicConfig -> topicConfig.getKey().equals(dynamicConsumer.getConfig().getKey()))));

        verify(topicDynamicConsumerConfiguration).sendRefreshDynamicConsumersEvent(eq(TENANT_KEY));
        verifyNoMoreInteractions(dynamicConsumerConfigurationService);
    }

    @Test
    public void testOnRefreshWhenConfigWasRemoved() {
        topicConfigurationService.onApplicationEvent(mock(ApplicationReadyEvent.class));

        refresh(UPDATE_KEY, readConfig(CONFIG_1));
        refresh(UPDATE_KEY, null);

        Map<String, List<DynamicConsumer>> topicConsumers = topicConfigurationService.getTenantTopicConsumers();
        assertTrue(topicConsumers.isEmpty());

        verify(topicDynamicConsumerConfiguration, times(2)).sendRefreshDynamicConsumersEvent(eq(TENANT_KEY));
        verifyNoMoreInteractions(dynamicConsumerConfigurationService);
    }

    @Test
    public void testOnRefreshWhenSpecNull() {
        topicConfigurationService.onApplicationEvent(mock(ApplicationReadyEvent.class));

        Map<String, List<DynamicConsumer>> topicConsumers = topicConfigurationService.getTenantTopicConsumers();
        int sizeBeforeRefresh = topicConsumers.size();

        refresh(UPDATE_KEY, "--- \n");

        assertEquals(sizeBeforeRefresh, topicConsumers.size());

        verify(topicDynamicConsumerConfiguration).sendRefreshDynamicConsumersEvent(eq(TENANT_KEY));
        verifyNoMoreInteractions(dynamicConsumerConfigurationService);
    }

    @Test
    public void testOnRefreshBeforeApplicationReady_shouldNotSendEvent() {
        refresh(UPDATE_KEY, readConfig(CONFIG_1));

        Map<String, List<DynamicConsumer>> topicConsumers = topicConfigurationService.getTenantTopicConsumers();
        assertEquals(1, topicConsumers.size());

        verify(topicDynamicConsumerConfiguration, never()).sendRefreshDynamicConsumersEvent(eq(TENANT_KEY));
    }

    @Test
    public void testOnApplicationReady_shouldSendEventsForAllTenants() {
        String updateKeyTenant2 = "/config/tenants/test2/some-ms/topic-consumers.yml";

        refresh(UPDATE_KEY, readConfig(CONFIG_1));
        refresh(updateKeyTenant2, readConfig(CONFIG_1));

        verify(topicDynamicConsumerConfiguration, never()).sendRefreshDynamicConsumersEvent(eq(TENANT_KEY));
        verify(topicDynamicConsumerConfiguration, never()).sendRefreshDynamicConsumersEvent(eq("test2"));

        topicConfigurationService.onApplicationEvent(mock(ApplicationReadyEvent.class));

        verify(topicDynamicConsumerConfiguration).sendRefreshDynamicConsumersEvent(eq(TENANT_KEY));
        verify(topicDynamicConsumerConfiguration).sendRefreshDynamicConsumersEvent(eq("test2"));
    }

    @Test
    public void shouldListenToMainFileAndFilesInFolder() {
        assertTrue(topicConfigurationService.isListeningConfiguration(UPDATE_KEY));
        assertTrue(topicConfigurationService.isListeningConfiguration(FOLDER + "a.yml"));
        assertFalse(topicConfigurationService.isListeningConfiguration(FOLDER + "nested/a.yml"));
        assertFalse(topicConfigurationService.isListeningConfiguration("/config/tenants/test/other-ms/topic-consumers/a.yml"));
    }

    @Test
    public void shouldApplyBatchOnceWhenRefreshFinished() {
        topicConfigurationService.onApplicationEvent(mock(ApplicationReadyEvent.class));

        topicConfigurationService.onRefresh(FOLDER + "b.yml", topic("B", "b"));
        topicConfigurationService.onRefresh(FOLDER + "a.yml", topic("A", "a"));
        topicConfigurationService.onRefresh(UPDATE_KEY, topic("MAIN", "main"));
        assertTrue(topicNames().isEmpty());
        verify(topicDynamicConsumerConfiguration, never()).sendRefreshDynamicConsumersEvent(TENANT_KEY);

        topicConfigurationService.refreshFinished(List.of(FOLDER + "b.yml", FOLDER + "a.yml", UPDATE_KEY));

        assertEquals(List.of("main", "a", "b"), topicNames());
        verify(topicDynamicConsumerConfiguration, times(1)).sendRefreshDynamicConsumersEvent(TENANT_KEY);
    }

    @Test
    public void shouldApplyAddedChangedAndDeletedFilesOfOneBatch() {
        refresh(UPDATE_KEY, topic("MAIN", "main"));
        refresh(FOLDER + "a.yml", topic("A", "a"));
        refresh(FOLDER + "b.yml", topic("B", "b"));

        topicConfigurationService.onRefresh(FOLDER + "a.yml", null);
        topicConfigurationService.onRefresh(FOLDER + "b.yml", topic("B", "b2"));
        topicConfigurationService.onRefresh(FOLDER + "c.yml", topic("C", "c"));
        topicConfigurationService.refreshFinished(List.of(FOLDER + "a.yml", FOLDER + "b.yml", FOLDER + "c.yml"));

        assertEquals(List.of("main", "b2", "c"), topicNames());
    }

    @Test
    public void shouldKeepTopicsOfFolderWhenMainFileIsDeleted() {
        refresh(UPDATE_KEY, topic("MAIN", "main"));
        refresh(FOLDER + "a.yml", topic("A", "a"));

        refresh(UPDATE_KEY, "");
        assertEquals(List.of("a"), topicNames());

        refresh(FOLDER + "a.yml", null);
        assertFalse(topicConfigurationService.getTenantTopicConsumers().containsKey(TENANT_KEY));
    }

    @Test
    public void shouldKeepLastValidContentOfBrokenFile() {
        refresh(FOLDER + "a.yml", topic("A", "a"));

        topicConfigurationService.onRefresh(FOLDER + "a.yml", "topics: [");
        topicConfigurationService.onRefresh(FOLDER + "b.yml", topic("B", "b"));
        topicConfigurationService.refreshFinished(List.of(FOLDER + "a.yml", FOLDER + "b.yml"));

        assertEquals(List.of("a", "b"), topicNames());
    }

    @Test
    public void shouldUseLastTopicWithSameKey() {
        refresh(FOLDER + "a.yml", topic("SAME", "a"));
        refresh(UPDATE_KEY, topic("SAME", "main"));
        assertEquals(List.of("a"), topicNames());

        refresh(FOLDER + "a.yml", null);
        assertEquals(List.of("main"), topicNames());
    }

    @Test
    public void shouldIgnoreFileWithEmptyTopics() {
        refresh(UPDATE_KEY, topic("MAIN", "main"));
        refresh(FOLDER + "a.yml", "topics:\n");
        assertEquals(List.of("main"), topicNames());
    }

    @Test
    public void shouldRefreshOnlyTenantsOfChangedFiles() {
        String otherTenantKey = "/config/tenants/test2/some-ms/topic-consumers/a.yml";
        refresh(otherTenantKey, topic("A", "a"));
        topicConfigurationService.onApplicationEvent(mock(ApplicationReadyEvent.class));
        verify(topicDynamicConsumerConfiguration, times(1)).sendRefreshDynamicConsumersEvent("test2");

        refresh(UPDATE_KEY, topic("MAIN", "main"));

        verify(topicDynamicConsumerConfiguration, times(1)).sendRefreshDynamicConsumersEvent(TENANT_KEY);
        verify(topicDynamicConsumerConfiguration, times(1)).sendRefreshDynamicConsumersEvent("test2");
        assertEquals(1, topicConfigurationService.getTenantTopicConsumers().get("test2").size());
    }

    private void refresh(String path, String config) {
        topicConfigurationService.onRefresh(path, config);
        topicConfigurationService.refreshFinished(List.of(path));
    }

    private List<String> topicNames() {
        return topicConfigurationService.getTenantTopicConsumers().getOrDefault(TENANT_KEY, List.of()).stream()
            .map(it -> it.getConfig().getTopicName())
            .toList();
    }

    private String topic(String key, String topicName) {
        return "topics:\n  - key: " + key + "\n    topicName: " + topicName + "\n";
    }

    @SneakyThrows
    private String readConfig(String name) {
        return IOUtils.toString(this.getClass().getResourceAsStream("/config/" + name), Charset.defaultCharset());
    }

    @SneakyThrows
    private TopicConsumersSpec getTopicConsumerSpec(String content) {
        return YamlMapperUtils.yamlDefaultMapper().readValue(content, TopicConsumersSpec.class);
    }

}
