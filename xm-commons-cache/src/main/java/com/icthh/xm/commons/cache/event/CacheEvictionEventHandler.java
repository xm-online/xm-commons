package com.icthh.xm.commons.cache.event;

import com.icthh.xm.commons.cache.TenantCacheManager;
import com.icthh.xm.commons.cache.service.DynamicCaffeineCacheManager;
import com.icthh.xm.commons.cache.service.TenantAwareCacheManager;
import com.icthh.xm.commons.messaging.event.system.EvictLocalCachesData;
import com.icthh.xm.commons.messaging.event.system.SystemEvent;
import com.icthh.xm.commons.messaging.event.system.SystemEventType;
import com.icthh.xm.commons.messaging.event.system.topic.SystemTopicEventHandler;
import com.icthh.xm.commons.tenant.JsonMapperUtils;
import com.icthh.xm.commons.tenant.TenantContextHolder;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import tools.jackson.databind.ObjectMapper;

import java.util.Collection;
import java.util.Map;

/**
 * Evicts in-memory tenant caches on every replica by the EVICT_LOCAL_CACHES event from the system topic.
 */
@Slf4j
@Component
@ConditionalOnExpression("'${application.tenant-cache.enabled:false}' == 'true' || '${application.tenant-memory-cache.enabled:false}' == 'true'")
public class CacheEvictionEventHandler implements SystemTopicEventHandler {

    private final String appName;
    private final TenantCacheManager tenantCacheManager;

    private final ObjectMapper mapper = JsonMapperUtils.getJsonMapperWithIgnore();

    public CacheEvictionEventHandler(@Value("${spring.application.name}") String appName,
                                     TenantContextHolder tenantContextHolder,
                                     DynamicCaffeineCacheManager caffeineCacheManager) {
        this.appName = appName;
        this.tenantCacheManager = new TenantAwareCacheManager(caffeineCacheManager, tenantContextHolder);
    }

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
        if (event.getData() != null && !(event.getData() instanceof Map)) {
            log.warn("Event ignored due to incorrect data format {}, data: {}", event, event.getData());
            return;
        }
        EvictLocalCachesData data = mapper.convertValue(event.getDataMap(), EvictLocalCachesData.class);
        if (!CollectionUtils.isEmpty(data.getServices()) && !data.getServices().contains(appName)) {
            return;
        }
        log.info("Evict local caches by event {}, caches: {}", event, data.getCaches());
        evictCaches(data.getCaches());
    }

    private void evictCaches(Collection<String> caches) {
        tenantCacheManager.getCacheNames().stream()
            .filter(name -> CollectionUtils.isEmpty(caches) || caches.contains(name))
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
