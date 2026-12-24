package com.icthh.xm.commons.cache.event;

import com.icthh.xm.commons.cache.TenantCacheManager;
import com.icthh.xm.commons.messaging.event.system.SystemEvent;
import com.icthh.xm.commons.messaging.event.system.SystemEventType;
import com.icthh.xm.commons.messaging.event.system.topic.SystemTopicAbstractHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.util.Collection;
import java.util.List;
import java.util.Map;

@Slf4j
@RequiredArgsConstructor
public class CacheEvictionEventHandler extends SystemTopicAbstractHandler {

    private final String appName;
    private final TenantCacheManager tenantCacheManager;

    @Override
    public boolean supports(String eventType) {
        return SystemEventType.EVICT_LOCAL_CACHES.equals(eventType);
    }

    @Override
    public void execute(SystemEvent event) {
        if (StringUtils.isBlank(event.getTenantKey())) {
            log.info("Event ignored due to tenantKey is empty {}", event);
            return;
        }
        if (!isDataValid(event)) {
            log.warn("Event ignored due to incorrect data format {}, data: {}", event, event.getData());
            return;
        }
        Collection<String> services = getList(event, "services");
        Collection<String> caches = getList(event, "caches");
        if (!services.isEmpty() && !services.contains(appName)) {
            return;
        }
        log.info("Evict local caches by event {}, caches: {}", event, caches);
        evictCaches(caches);
    }

    private boolean isDataValid(SystemEvent event) {
        Object data = event.getData();
        Object services = event.getDataMap().get("services");
        Object caches = event.getDataMap().get("caches");
        return (data == null || data instanceof Map)
            && (services == null || services instanceof Collection)
            && (caches == null || caches instanceof Collection);
    }

    @SuppressWarnings("unchecked")
    private Collection<String> getList(SystemEvent event, String key) {
        Collection<String> list = (Collection<String>) event.getDataMap().get(key);
        return list == null ? List.of() : list;
    }

    private void evictCaches(Collection<String> caches) {
        tenantCacheManager.getCacheNames().stream()
            .filter(name -> caches.isEmpty() || caches.contains(name))
            .forEach(this::evictCache);
    }

    private void evictCache(String name) {
        try {
            tenantCacheManager.getCache(name).clear();
            log.info("Cache [{}] evicted", name);
        } catch (RuntimeException e) {
            // e.g. the cache was removed from cache.yml, but is still in the list of names
            log.warn("Cache [{}] is not evicted", name, e);
        }
    }

}
