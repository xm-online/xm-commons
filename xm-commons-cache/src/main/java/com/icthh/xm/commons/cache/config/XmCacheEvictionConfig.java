package com.icthh.xm.commons.cache.config;

import com.icthh.xm.commons.cache.event.CacheEvictionEventHandler;
import com.icthh.xm.commons.cache.service.DynamicCaffeineCacheManager;
import com.icthh.xm.commons.cache.service.TenantAwareCacheManager;
import com.icthh.xm.commons.tenant.TenantContextHolder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Evicts in-memory tenant caches on every replica by the EVICT_LOCAL_CACHES event from the system topic.
 */
@Configuration
@ConditionalOnExpression("${application.tenant-cache.enabled:false} || ${application.tenant-memory-cache.enabled:false}")
public class XmCacheEvictionConfig {

    @Bean
    public CacheEvictionEventHandler cacheEvictionEventHandler(@Value("${spring.application.name}") String appName,
                                                               TenantContextHolder tenantContextHolder,
                                                               DynamicCaffeineCacheManager caffeineCacheManager) {
        return new CacheEvictionEventHandler(appName,
            new TenantAwareCacheManager(caffeineCacheManager, tenantContextHolder));
    }

}
