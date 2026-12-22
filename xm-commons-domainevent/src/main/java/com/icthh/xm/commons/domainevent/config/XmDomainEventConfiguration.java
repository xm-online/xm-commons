package com.icthh.xm.commons.domainevent.config;

import com.icthh.xm.commons.config.client.api.AbstractMultiFileConfiguration;
import com.icthh.xm.commons.domainevent.config.event.InitSourceEventPublisher;
import com.icthh.xm.commons.domainevent.domain.enums.DefaultDomainEventSource;
import com.icthh.xm.commons.domainevent.service.Transport;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Domain event sources of a tenant, collected from domainevent.yml and domainevent/*.yml.
 * <p>
 * Every file is enabled on its own. When files describe the same source:
 * <ul>
 * <li>a db event is published when it matches the filter of at least one file;</li>
 * <li>web filters and transformations are joined in the order of files, headers are united;</li>
 * <li>transport is taken from the first file, as a source has only one transport.</li>
 * </ul>
 */
@Slf4j
@Component
public class XmDomainEventConfiguration extends AbstractMultiFileConfiguration<EventPublisherConfig> {

    private final AntPathMatcher matcher = new AntPathMatcher();
    private final InitSourceEventPublisher initSourceEventPublisher;
    private final ApplicationContext applicationContext;

    private final Map<String, TenantDomainEventConfig> configByTenant = new ConcurrentHashMap<>();

    public XmDomainEventConfiguration(@Value("${spring.application.name}") String appName,
                                      InitSourceEventPublisher initSourceEventPublisher,
                                      ApplicationContext applicationContext) {
        super(EventPublisherConfig.class, "/config/tenants/{tenant}/" + appName + "/domainevent");
        this.initSourceEventPublisher = initSourceEventPublisher;
        this.applicationContext = applicationContext;
    }

    /**
     * @return db source from the first file where it is enabled, or from the first file if it is disabled everywhere;
     * use {@link #getDbSourceConfigs} to take all files into account
     */
    public DbSourceConfig getDbSourceConfig(String tenantKey, String source) {
        return firstEnabled(getDbSourceConfigs(tenantKey, source));
    }

    /**
     * @return db source configs with the given key, one per file
     */
    public List<DbSourceConfig> getDbSourceConfigs(String tenantKey, String source) {
        return getTenantConfig(tenantKey).getSources(source, DbSourceConfig.class);
    }

    /**
     * @return web source from the first file where it is enabled, or from the first file if it is disabled everywhere
     */
    public WebSourceConfig getWebSourceConfig(String tenantKey, String source) {
        return firstEnabled(getTenantConfig(tenantKey).getSources(source, WebSourceConfig.class));
    }

    public Transport getTransport(String tenantKey, String source) {
        Objects.requireNonNull(tenantKey, "Tenant key does not exists!");
        return Optional
            .ofNullable(getTenantConfig(tenantKey).transports().get(source))
            .orElseThrow(() -> new IllegalStateException(
                String.format("Transport is not configured for tenant: %s and source: %s", tenantKey, source))
            );
    }

    @Override
    protected void onTenantSpecsChanged(String tenantKey, List<EventPublisherConfig> specs) {
        List<Map<String, SourceConfig>> sources = specs.stream()
            .filter(EventPublisherConfig::isEnabled)
            .map(EventPublisherConfig::getSources)
            .filter(Objects::nonNull)
            .toList();
        if (sources.isEmpty()) {
            configByTenant.remove(tenantKey);
            return;
        }

        Map<String, String> transportNames = getTransportNames(tenantKey, sources);
        configByTenant.put(tenantKey, buildTenantConfig(sources, getTransports(tenantKey, transportNames)));
        initSourceEventPublisher.publish(tenantKey, sources.stream()
            .flatMap(it -> it.values().stream())
            .filter(Objects::nonNull)
            .toList());
    }

    @Override
    protected boolean isLastValidSpecKept() {
        return false;
    }

    private TenantDomainEventConfig getTenantConfig(String tenantKey) {
        return configByTenant.getOrDefault(tenantKey, TenantDomainEventConfig.EMPTY);
    }

    private <T extends SourceConfig> T firstEnabled(List<T> sources) {
        return sources.stream()
            .filter(SourceConfig::isEnabled)
            .findFirst()
            .orElseGet(() -> sources.isEmpty() ? null : sources.get(0));
    }

    private Map<String, String> getTransportNames(String tenantKey, List<Map<String, SourceConfig>> sources) {
        Map<String, String> transportNames = new LinkedHashMap<>();
        sources.forEach(fileSources -> fileSources.forEach((source, config) -> {
            if (config == null || !config.isEnabled()) {
                return;
            }
            String used = transportNames.putIfAbsent(source, config.getTransport());
            if (used != null && !used.equals(config.getTransport())) {
                log.error("[{}] Source {} has different transports in different files: {} is used, {} is ignored",
                    tenantKey, source, used, config.getTransport());
            }
        }));
        return transportNames;
    }

    private Map<String, Transport> getTransports(String tenantKey, Map<String, String> transportNames) {
        Map<String, Transport> transports = new HashMap<>();
        transportNames.forEach((source, transportName) -> {
            try {
                transports.put(source, applicationContext.getBean(transportName, Transport.class));
            } catch (Exception e) {
                log.error("[{}] Transport {} of source {} is not available", tenantKey, transportName, source, e);
            }
        });
        return transports;
    }

    private TenantDomainEventConfig buildTenantConfig(List<Map<String, SourceConfig>> sources,
                                                      Map<String, Transport> transports) {
        List<WebSourceConfig> webSources = sources.stream()
            .map(it -> it.get(DefaultDomainEventSource.WEB.getCode()))
            .filter(WebSourceConfig.class::isInstance)
            .map(WebSourceConfig.class::cast)
            .filter(SourceConfig::isEnabled)
            .toList();
        return new TenantDomainEventConfig(
            sources,
            transports,
            join(webSources, WebSourceConfig::getTransform).toList(),
            join(webSources, WebSourceConfig::getFilter).toList(),
            join(webSources, WebSourceConfig::getHeaders).collect(Collectors.toSet())
        );
    }

    private <T> Stream<T> join(List<WebSourceConfig> webSources, Function<WebSourceConfig, Collection<T>> getter) {
        return webSources.stream()
            .map(getter)
            .filter(Objects::nonNull)
            .flatMap(Collection::stream);
    }

    public List<FilterConfig> getFilterListByTenant(String tenantKey) {
        return getTenantConfig(tenantKey).filters();
    }

    public Set<String> getTenantHeaders(String tenantKey) {
        return getTenantConfig(tenantKey).headers();
    }

    public String getOperationMapping(String tenantKey, String method, String url) {
        return getOperationByUrl(method, getTenantConfig(tenantKey).transforms().stream(), url);
    }

    private String getOperationByUrl(String method, Stream<TransformMappingConfig> transformMappingConfigs, String url) {
        switch (method) {
            case "GET":
                return getOperationName(url, transformMappingConfigs.filter(createOperationPredicate("GET")), "viewed");
            case "POST":
                return getOperationName(url, transformMappingConfigs.filter(createOperationPredicate("POST")), "created");
            case "PUT":
                return getOperationName(url, transformMappingConfigs.filter(createOperationPredicate("PUT")), "changed");
            case "DELETE":
                return getOperationName(url, transformMappingConfigs.filter(createOperationPredicate("DELETE")), "deleted");
            default:
                return "";
        }
    }

    private Predicate<TransformMappingConfig> createOperationPredicate(String operationName) {
        return transformMappingConfig -> transformMappingConfig.getHttpOperation().contains(operationName);
    }

    private String getOperationName(String url, Stream<TransformMappingConfig> transformMappingConfigs,
                                    String defaultValue) {
        return transformMappingConfigs
            .filter(it -> matcher.match(it.getUrlPattern(), url))
            .findFirst()
            .map(it -> fillTemplate(url, it))
            .orElse(getDefaultOperation(url, defaultValue));
    }

    private String fillTemplate(final String url, final TransformMappingConfig it) {
        String operationText = it.getOperationName();
        Map<String, String> variables = matcher.extractUriTemplateVariables(it.getUrlPattern(), url);
        for (Map.Entry<String, String> e : variables.entrySet()) {
            operationText = operationText.replace("{" + e.getKey() + "}", e.getValue());
        }

        return operationText;
    }

    private String getDefaultOperation(String url, String defaultValue) {
        return getResourceName(url) + " " + defaultValue;
    }

    private String getResourceName(String path) {
        String name = StringUtils.removeStart(path, "/api/");
        if (StringUtils.startsWith(name, "_search")) {
            name = StringUtils.substringAfter(name, "/");
        }
        return StringUtils.defaultIfBlank(StringUtils.substringBefore(name, "/"), "unknown");
    }

    /**
     * State of a tenant. It is immutable and is replaced as a whole, so a reader never sees a half of an update.
     */
    private record TenantDomainEventConfig(List<Map<String, SourceConfig>> sources,
                                           Map<String, Transport> transports,
                                           List<TransformMappingConfig> transforms,
                                           List<FilterConfig> filters,
                                           Set<String> headers) {

        private static final TenantDomainEventConfig EMPTY =
            new TenantDomainEventConfig(List.of(), Map.of(), List.of(), List.of(), Set.of());

        private <T extends SourceConfig> List<T> getSources(String source, Class<T> type) {
            return sources.stream()
                .map(it -> it.get(source))
                .filter(type::isInstance)
                .map(type::cast)
                .toList();
        }
    }
}
