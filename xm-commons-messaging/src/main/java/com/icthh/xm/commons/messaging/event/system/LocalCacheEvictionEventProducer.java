package com.icthh.xm.commons.messaging.event.system;

import com.icthh.xm.commons.logging.util.MdcUtils;
import com.icthh.xm.commons.tenant.JsonMapperUtils;
import com.icthh.xm.commons.topic.service.KafkaTemplateService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
@RequiredArgsConstructor
@Slf4j
public class LocalCacheEvictionEventProducer {

    private final KafkaTemplateService kafkaTemplateService;

    private final ObjectMapper mapper = JsonMapperUtils.getDefaultJsonMapper();

    @Value("${spring.application.name}")
    private String appName;

    @Value("${application.kafka-system-topic:system_topic}")
    private String topicName;

    /**
     * Build EVICT_LOCAL_CACHES message for system topic event and send it.
     *
     * @param tenantKey the tenant key
     * @param services  application names of target services, null or empty for all services
     * @param caches    cache names from cache.yml, null or empty for all CAFFEINE caches of the tenant
     */
    public void sendEvent(String tenantKey, Collection<String> services, Collection<String> caches) {
        SystemEvent event = buildSystemEvent(tenantKey, services, caches);
        send(mapper.writeValueAsString(event));
    }

    private SystemEvent buildSystemEvent(String tenantKey, Collection<String> services, Collection<String> caches) {
        SystemEvent event = new SystemEvent();
        event.setEventType(SystemEventType.EVICT_LOCAL_CACHES);
        event.setEventId(MdcUtils.getRid());
        event.setMessageSource(appName);
        event.setTenantKey(tenantKey);
        event.setData(Map.of(
            "services", Objects.requireNonNullElse(services, List.of()),
            "caches", Objects.requireNonNullElse(caches, List.of())));
        return event;
    }

    private void send(String content) {
        log.info("Sending system topic event to kafka-topic = '{}', data = '{}'", topicName, content);
        kafkaTemplateService.send(topicName, content);
    }

}
