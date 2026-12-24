package com.icthh.xm.commons.messaging.event.system.topic;

import com.icthh.xm.commons.messaging.event.system.SystemEvent;
import com.icthh.xm.commons.tenant.TenantContextHolder;
import com.icthh.xm.commons.tenant.TenantKey;
import com.icthh.xm.commons.tenant.internal.DefaultTenantContextHolder;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class SystemTopicEventConsumerUnitTest {

    private final TenantContextHolder tenantContextHolder = new DefaultTenantContextHolder();
    private final List<String> executed = new ArrayList<>();

    @Before
    public void setUp() {
        tenantContextHolder.getPrivilegedContext().destroyCurrentContext();
    }

    @Test
    public void onlyHandlersOfEventTypeAreExecutedInTenantContext() {
        consume("{\"eventType\":\"A\",\"tenantKey\":\"tenant1\"}", handler("first", "A"), handler("other", "B"),
            handler("second", "A"));

        assertEquals(List.of("first:TENANT1", "second:TENANT1"), executed);
        assertFalse(tenantContextHolder.getContext().isInitialized());
    }

    @Test
    public void eventWithoutTenantKeyIsExecutedWithoutTenant() {
        consume("{\"eventType\":\"A\"}", handler("first", "A"));

        assertEquals(List.of("first:null"), executed);
    }

    @Test
    public void failedHandlerDoesNotStopOthers() {
        SystemTopicAbstractHandler failed = new SystemTopicAbstractHandler() {
            @Override
            public boolean supports(String eventType) {
                return true;
            }

            @Override
            public void execute(SystemEvent event) {
                throw new IllegalArgumentException("test");
            }
        };

        consume("{\"eventType\":\"A\",\"tenantKey\":\"TENANT1\"}", failed, handler("second", "A"));

        assertEquals(List.of("second:TENANT1"), executed);
        assertFalse(tenantContextHolder.getContext().isInitialized());
    }

    @Test
    public void unreadableMessageAndUnknownTypeAreIgnored() {
        consume("not a json", handler("first", "A"));
        consume("{\"tenantKey\":\"TENANT1\"}", handler("first", "A"));
        consume("{\"eventType\":\"C\",\"tenantKey\":\"TENANT1\"}", handler("first", "A"));

        assertEquals(List.of(), executed);
    }

    @Test
    public void emptyMessageIsIgnored() {
        consume("null", handler("first", "A"));
        consume(null, handler("first", "A"));

        assertEquals(List.of(), executed);
    }

    private void consume(String value, SystemTopicAbstractHandler... handlers) {
        new SystemTopicEventConsumer(List.of(handlers), tenantContextHolder)
            .consumeEvent(new ConsumerRecord<>("system_topic", 0, 0, null, value));
    }

    private SystemTopicAbstractHandler handler(String name, String type) {
        return new SystemTopicAbstractHandler() {
            @Override
            public boolean supports(String eventType) {
                return type.equals(eventType);
            }

            @Override
            public void execute(SystemEvent event) {
                executed.add(name + ":" + tenantContextHolder.getContext().getTenantKey()
                    .map(TenantKey::getValue).orElse(null));
            }
        };
    }

}
