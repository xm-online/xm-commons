package com.icthh.xm.commons.cache.event;

import com.github.benmanes.caffeine.cache.Ticker;
import com.icthh.xm.commons.cache.TenantCacheManager;
import com.icthh.xm.commons.cache.service.CacheUtilityClass;
import com.icthh.xm.commons.cache.service.DynamicCaffeineCacheManager;
import com.icthh.xm.commons.cache.service.InitCachesEvent;
import com.icthh.xm.commons.cache.service.TenantAwareCacheManager;
import com.icthh.xm.commons.messaging.event.system.topic.SystemTopicEventConsumer;
import com.icthh.xm.commons.tenant.TenantContextHolder;
import com.icthh.xm.commons.tenant.internal.DefaultTenantContextHolder;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.Before;
import org.junit.Test;
import org.springframework.cache.Cache;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class CacheEvictionEventHandlerUnitTest {

    private static final String README_EVENT = """
        {
          "eventId": "a1b2c3",
          "messageSource": "manual",
          "eventType": "EVICT_LOCAL_CACHES",
          "tenantKey": "TENANT1",
          "startDate": "2026-12-23T10:00:00Z",
          "data": { "services": ["entity", "gate"], "caches": ["cacheA"] }
        }
        """;

    private final TenantContextHolder tenantContextHolder = new DefaultTenantContextHolder();
    private final DynamicCaffeineCacheManager cacheManager =
        new DynamicCaffeineCacheManager(Ticker.systemTicker(), new SimpleMeterRegistry());
    private final SystemTopicEventConsumer consumer =
        consumer(new TenantAwareCacheManager(cacheManager, tenantContextHolder));

    @Before
    public void setUp() {
        tenantContextHolder.getPrivilegedContext().destroyCurrentContext();
        configure("TENANT1", "cacheA", "cacheB");
        configure("TENANT2", "cacheA");
        fillCaches();
    }

    @Test
    public void evictsOnlyNamedCacheOfTenant() {
        consume(README_EVENT);

        assertCaches(null, "value");
        assertFalse(tenantContextHolder.getContext().isInitialized());
    }

    @Test
    public void evictsAllCachesOfTenantWhenListsAreAbsentOrEmpty() {
        for (String data : new String[]{"null", "{}", "{\"services\":null,\"caches\":null}",
            "{\"services\":[],\"caches\":[]}"}) {
            fillCaches();
            consume(event("\"TENANT1\"", data));
            assertCaches(null, null);
        }
    }

    @Test
    public void evictsByTenantKeyInLowerCase() {
        consume(event("\"tenant1\"", "null"));

        assertCaches(null, null);
    }

    @Test
    public void unknownCacheNameHasNoEffect() {
        consume(event("\"TENANT1\"", "{\"caches\":[\"unknown\"]}"));

        assertCaches("value", "value");
    }

    @Test
    public void ignoresEventForOtherService() {
        consume(event("\"TENANT1\"", "{\"services\":[\"gate\"]}"));

        assertCaches("value", "value");
    }

    @Test
    public void ignoresMissingAndInvalidTenantKey() {
        consume("{\"eventType\":\"EVICT_LOCAL_CACHES\"}");
        consume(event("\" \"", "null"));
        consume(event("\"TENANT1@\"", "null"));

        assertCaches("value", "value");
    }

    @Test
    public void ignoresOtherEventTypesAndUnreadableMessage() {
        consume("{\"eventType\":\"API_KEY_UPDATED\",\"tenantKey\":\"TENANT1\",\"data\":{\"apiKeyHash\":\"x\"}}");
        consume("{\"tenantKey\":\"TENANT1\"}");
        consume("not a json");

        assertCaches("value", "value");
    }

    @Test
    public void ignoresEventWhenDataIsNotObject() {
        consume(event("\"TENANT1\"", "\"entity\""));
        consume(event("\"TENANT1\"", "[\"entity\"]"));

        assertCaches("value", "value");
    }

    @Test
    public void ignoresEventWhenServicesOrCachesIsNotList() {
        consume(event("\"TENANT1\"", "{\"services\":\"entity\"}"));
        consume(event("\"TENANT1\"", "{\"caches\":\"cacheA\"}"));

        assertCaches("value", "value");
    }

    @Test
    public void failedCacheDoesNotStopOthers() {
        Cache failedCache = mock(Cache.class);
        Cache cache = mock(Cache.class);
        doThrow(new IllegalArgumentException("failed")).when(failedCache).clear();
        TenantCacheManager tenantCacheManager = mock(TenantCacheManager.class);
        when(tenantCacheManager.getCacheNames()).thenReturn(List.of("failed", "cacheA"));
        when(tenantCacheManager.getCache("failed")).thenReturn(failedCache);
        when(tenantCacheManager.getCache("cacheA")).thenReturn(cache);

        consumer(tenantCacheManager).consumeEvent(new ConsumerRecord<>("system_topic", 0, 0, null, event("\"TENANT1\"", "null")));

        verify(failedCache).clear();
        verify(cache).clear();
    }

    @Test
    public void cacheRemovedFromConfigDoesNotStopOthers() {
        configure("TENANT1", "a", "removed", "z", "cacheA", "cacheB");
        put("TENANT1@a");
        put("TENANT1@removed");
        put("TENANT1@z");
        configure("TENANT1", "a", "z", "cacheA", "cacheB");
        assertTrue(cacheManager.getCacheNames().contains("TENANT1@removed"));

        consume(event("\"TENANT1\"", "null"));

        assertNull(get("TENANT1@a"));
        assertNull(get("TENANT1@z"));
        assertCaches(null, null);
    }

    private void assertCaches(String cacheA, String cacheB) {
        assertEquals(cacheA, get("TENANT1@cacheA"));
        assertEquals(cacheB, get("TENANT1@cacheB"));
        assertEquals("value", get("TENANT2@cacheA"));
    }

    private void fillCaches() {
        put("TENANT1@cacheA");
        put("TENANT1@cacheB");
        put("TENANT2@cacheA");
    }

    private void configure(String tenant, String... names) {
        cacheManager.cleanTenantConfig(cacheManager.applyTenantConfig(new InitCachesEvent(this, tenant,
            Arrays.stream(names).map(CacheUtilityClass::buildCfg).toList())));
    }

    private void put(String key) {
        cacheManager.getCache(key).put("key", "value");
    }

    private String get(String key) {
        return cacheManager.getCache(key).get("key", String.class);
    }

    private static String event(String tenantKey, String data) {
        return "{\"eventType\":\"EVICT_LOCAL_CACHES\",\"tenantKey\":" + tenantKey + ",\"data\":" + data + "}";
    }

    private SystemTopicEventConsumer consumer(TenantCacheManager tenantCacheManager) {
        return new SystemTopicEventConsumer(List.of(new CacheEvictionEventHandler("entity", tenantCacheManager)),
            tenantContextHolder);
    }

    private void consume(String value) {
        consumer.consumeEvent(new ConsumerRecord<>("system_topic", 0, 0, null, value));
    }

}
