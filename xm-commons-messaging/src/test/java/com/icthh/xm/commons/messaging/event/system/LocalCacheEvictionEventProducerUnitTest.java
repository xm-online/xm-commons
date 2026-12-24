package com.icthh.xm.commons.messaging.event.system;

import com.icthh.xm.commons.tenant.JsonMapperUtils;
import com.icthh.xm.commons.topic.service.KafkaTemplateService;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

public class LocalCacheEvictionEventProducerUnitTest {

    private final KafkaTemplateService kafka = mock(KafkaTemplateService.class);
    private final LocalCacheEvictionEventProducer producer = new LocalCacheEvictionEventProducer(kafka);

    @Before
    public void setUp() {
        ReflectionTestUtils.setField(producer, "appName", "config");
        ReflectionTestUtils.setField(producer, "topicName", "system_topic");
    }

    @Test
    public void sendsEventWithServicesAndCaches() {
        producer.sendEvent("TENANT1", List.of("gate"), List.of("cacheA"));

        SystemEvent event = sentEvent();
        assertEquals("EVICT_LOCAL_CACHES", event.getEventType());
        assertEquals("config", event.getMessageSource());
        assertEquals("TENANT1", event.getTenantKey());
        assertEquals(Map.of("services", List.of("gate"), "caches", List.of("cacheA")), event.getDataMap());
    }

    @Test
    public void sendsEmptyListsWhenServicesAndCachesAreAbsent() {
        producer.sendEvent("TENANT1", null, null);

        assertEquals(Map.of("services", List.of(), "caches", List.of()), sentEvent().getDataMap());
    }

    private SystemEvent sentEvent() {
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(kafka).send(eq("system_topic"), json.capture());
        return JsonMapperUtils.getDefaultJsonMapper().readValue(json.getValue(), SystemEvent.class);
    }

}
