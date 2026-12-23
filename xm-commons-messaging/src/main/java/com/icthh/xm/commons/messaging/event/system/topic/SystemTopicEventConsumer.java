package com.icthh.xm.commons.messaging.event.system.topic;

import com.icthh.xm.commons.logging.util.MdcUtils;
import com.icthh.xm.commons.messaging.event.system.SystemEvent;
import com.icthh.xm.commons.tenant.JsonMapperUtils;
import com.icthh.xm.commons.tenant.TenantContextHolder;
import com.icthh.xm.commons.tenant.TenantContextUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * Passes a system topic event to the handlers that support its type.
 */
@Slf4j
@RequiredArgsConstructor
public class SystemTopicEventConsumer {

    private final List<SystemTopicAbstractHandler> handlers;
    private final TenantContextHolder tenantContextHolder;

    public boolean hasHandlers() {
        return !handlers.isEmpty();
    }

    /**
     * Consume system topic event message.
     *
     * @param message the system topic event message
     */
    public void consumeEvent(ConsumerRecord<String, String> message) {
        MdcUtils.putRid();
        try {
            log.info("Consume event from topic [{}]", message.topic());
            ObjectMapper mapper = JsonMapperUtils.getJsonMapperWithIgnore();
            SystemEvent event = message.value() == null ? null : mapper.readValue(message.value(), SystemEvent.class);
            if (event == null) {
                log.warn("Event ignored due to empty message from topic [{}]", message.topic());
                return;
            }
            handlers.forEach(handler -> executeHandlerSafely(handler, event));
        } catch (JacksonException e) {
            log.error("System topic message has incorrect format: '{}'", message.value(), e);
        } finally {
            MdcUtils.removeRid();
        }
    }

    private void executeHandlerSafely(SystemTopicAbstractHandler handler, SystemEvent event) {
        try {
            executeHandler(handler, event);
        } catch (Exception e) {
            log.error("Handler [{}] failed to process event [{}] for tenant [{}]: {}",
                handler.getClass().getSimpleName(), event.getEventType(), event.getTenantKey(), e.getMessage(), e);
        }
    }

    private void executeHandler(SystemTopicAbstractHandler handler, SystemEvent event) {
        if (!handler.supports(event.getEventType())) {
            return;
        }
        String tenantKey = event.getTenantKey();
        Runnable task = () -> handler.execute(event);
        if (StringUtils.isBlank(tenantKey)) {
            task.run();
        } else {
            tenantContextHolder.getPrivilegedContext()
                .execute(TenantContextUtils.buildTenant(tenantKey.toUpperCase()), task);
        }
    }

}
