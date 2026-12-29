package com.icthh.xm.commons.cache.event;

import com.icthh.xm.commons.cache.config.XmTenantCacheConfig;
import com.icthh.xm.commons.cache.config.XmTenantLepCacheConfig;
import com.icthh.xm.commons.tenant.TenantContextHolder;
import com.icthh.xm.commons.tenant.internal.DefaultTenantContextHolder;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

public class CacheEvictionEventHandlerConditionUnitTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(TestConfig.class, XmTenantCacheConfig.class, XmTenantLepCacheConfig.class,
            CacheEvictionEventHandler.class)
        .withPropertyValues("spring.application.name=entity");

    @Test
    public void noHandlerWhenTenantCachesAreDisabled() {
        runner.run(context -> assertThat(context).hasNotFailed()
            .doesNotHaveBean(CacheEvictionEventHandler.class));
        runner.withPropertyValues("application.tenant-cache.enabled=false",
                "application.tenant-memory-cache.enabled=false")
            .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(CacheEvictionEventHandler.class));
    }

    @Test
    public void handlerWhenAnyTenantCacheIsEnabled() {
        runner.withPropertyValues("application.tenant-cache.enabled=true")
            .run(context -> assertThat(context).hasNotFailed().hasSingleBean(CacheEvictionEventHandler.class));
        runner.withPropertyValues("application.tenant-memory-cache.enabled=true")
            .run(context -> assertThat(context).hasNotFailed().hasSingleBean(CacheEvictionEventHandler.class));
        runner.withPropertyValues("application.tenant-cache.enabled=true",
                "application.tenant-memory-cache.enabled=true")
            .run(context -> assertThat(context).hasNotFailed().hasSingleBean(CacheEvictionEventHandler.class));
    }

    @Test
    public void emptyFlagIsTreatedAsDisabled() {
        runner.withPropertyValues("application.tenant-cache.enabled=",
                "application.tenant-memory-cache.enabled=")
            .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(CacheEvictionEventHandler.class));
        runner.withPropertyValues("application.tenant-cache.enabled=true",
                "application.tenant-memory-cache.enabled=")
            .run(context -> assertThat(context).hasNotFailed().hasSingleBean(CacheEvictionEventHandler.class));
        runner.withPropertyValues("application.tenant-cache.enabled=",
                "application.tenant-memory-cache.enabled=true")
            .run(context -> assertThat(context).hasNotFailed().hasSingleBean(CacheEvictionEventHandler.class));
    }

    @Configuration
    static class TestConfig {

        @Bean
        TenantContextHolder tenantContextHolder() {
            return new DefaultTenantContextHolder();
        }

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }
    }

}
