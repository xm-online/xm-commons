package com.icthh.xm.commons.messaging.event.system;

import com.icthh.xm.commons.logging.util.MdcUtils;
import com.icthh.xm.commons.security.XmAuthenticationContextHolder;
import com.icthh.xm.commons.tenant.JsonMapperUtils;
import com.icthh.xm.commons.topic.service.KafkaTemplateService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
@Slf4j
public class SystemTopicEventProducer {

    private final KafkaTemplateService kafkaTemplateService;
    private final XmAuthenticationContextHolder authContextHolder;

    private final ObjectMapper mapper = JsonMapperUtils.getDefaultJsonMapper();

    @Value("${spring.application.name}")
    private String appName;

    @Value("${application.kafka-system-topic:system_topic}")
    private String topicName;

    /**
     * Build message for system topic event and send it.
     *
     * @param eventType the event type
     * @param tenantKey the tenant key
     * @param data      the event data
     */
    public void sendEvent(String eventType, String tenantKey, Object data) {
        String content = mapper.writeValueAsString(buildSystemEvent(eventType, tenantKey, data));
        log.info("Sending system topic event to kafka-topic = '{}', eventType = '{}', tenantKey = '{}', data.length = '{}'",
            topicName, eventType, tenantKey, content.length());
        kafkaTemplateService.send(topicName, content);
    }

    private SystemEvent buildSystemEvent(String eventType, String tenantKey, Object data) {
        SystemEvent event = new SystemEvent();
        event.setEventType(eventType);
        event.setEventId(MdcUtils.getRid());
        event.setMessageSource(appName);
        event.setTenantKey(tenantKey);
        event.setUserLogin(authContextHolder.getContext().getLogin().orElse(null));
        event.setData(data);
        return event;
    }

}
