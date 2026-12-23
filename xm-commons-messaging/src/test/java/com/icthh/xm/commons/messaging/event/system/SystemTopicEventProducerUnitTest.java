package com.icthh.xm.commons.messaging.event.system;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.icthh.xm.commons.security.XmAuthenticationContext;
import com.icthh.xm.commons.security.XmAuthenticationContextHolder;
import com.icthh.xm.commons.tenant.JsonMapperUtils;
import com.icthh.xm.commons.topic.service.KafkaTemplateService;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class SystemTopicEventProducerUnitTest {

    private final KafkaTemplateService kafka = mock(KafkaTemplateService.class);
    private final XmAuthenticationContextHolder authContextHolder = mock(XmAuthenticationContextHolder.class);
    private final XmAuthenticationContext authContext = mock(XmAuthenticationContext.class);
    private final SystemTopicEventProducer producer = new SystemTopicEventProducer(kafka, authContextHolder);

    @Before
    public void setUp() {
        ReflectionTestUtils.setField(producer, "appName", "config");
        ReflectionTestUtils.setField(producer, "topicName", "system_topic");
        when(authContextHolder.getContext()).thenReturn(authContext);
        when(authContext.getLogin()).thenReturn(Optional.empty());
    }

    @Test
    public void sendsEventWithData() {
        producer.sendEvent("TEST_EVENT", "TENANT1", Map.of("key", List.of("value")));

        SystemEvent event = sentEvent();
        assertEquals("TEST_EVENT", event.getEventType());
        assertEquals("config", event.getMessageSource());
        assertEquals("TENANT1", event.getTenantKey());
        assertEquals(Map.of("key", List.of("value")), event.getDataMap());
    }

    @Test
    public void sendsObjectDataAsJsonObject() {
        producer.sendEvent("EVICT_LOCAL_CACHES", "TENANT1", new EvictLocalCachesData(List.of("gate"), List.of("cacheA")));

        assertEquals(Map.of("services", List.of("gate"), "caches", List.of("cacheA")), sentEvent().getDataMap());
    }

    @Test
    public void sendsLoginOfCurrentUser() {
        when(authContext.getLogin()).thenReturn(Optional.of("admin"));

        producer.sendEvent("TEST_EVENT", "TENANT1", Map.of());

        assertEquals("admin", sentEvent().getUserLogin());
    }

    @Test
    public void sendsEventWithoutLoginWhenUserIsAbsent() {
        producer.sendEvent("TEST_EVENT", "TENANT1", Map.of());

        assertNull(sentEvent().getUserLogin());
    }

    @Test
    public void logsEventWithoutDataAndLogin() {
        when(authContext.getLogin()).thenReturn(Optional.of("secret-login"));
        Logger logger = (Logger) LoggerFactory.getLogger(SystemTopicEventProducer.class);
        Level oldLevel = logger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.setLevel(Level.DEBUG);
        logger.addAppender(appender);
        try {
            producer.sendEvent("TEST_EVENT", "TENANT1", Map.of("secret-key", "secret-value"));
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(oldLevel);
        }

        assertEquals(1, appender.list.size());
        assertEquals("Sending system topic event to kafka-topic = 'system_topic', eventType = 'TEST_EVENT', "
            + "tenantKey = 'TENANT1', data.length = '" + sentContent().length() + "'",
            appender.list.get(0).getFormattedMessage());
    }

    private SystemEvent sentEvent() {
        return JsonMapperUtils.getDefaultJsonMapper().readValue(sentContent(), SystemEvent.class);
    }

    private String sentContent() {
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(kafka).send(eq("system_topic"), json.capture());
        return json.getValue();
    }

}
