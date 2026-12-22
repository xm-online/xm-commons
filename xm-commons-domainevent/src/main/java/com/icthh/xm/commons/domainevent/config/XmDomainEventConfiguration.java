package com.icthh.xm.commons.domainevent.config;

import com.icthh.xm.commons.config.client.api.AbstractMultiFileConfiguration;
import com.icthh.xm.commons.domainevent.config.event.InitSourceEventPublisher;
import com.icthh.xm.commons.domainevent.domain.enums.DefaultDomainEventSource;
import com.icthh.xm.commons.domainevent.service.Transport;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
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
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Domain event sources of a tenant, collected from domainevent.yml and domainevent/*.yml.
 * <p>
 * Every file is enabled on its own. When files describe the same source:
 * <ul>
 * <li>db dsl filters, web filters and web transformations are joined in the order of files, web headers are united;</li>
 * <li>transport and the key of the db filter are taken from the first file that has them, as a source has only one.</li>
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

    public DbSourceConfig getDbSourceConfig(String tenantKey, String source) {
        return getSourceConfig(tenantKey, source, DbSourceConfig.class);
    }

    public WebSourceConfig getWebSourceConfig(String tenantKey, String source) {
        return getSourceConfig(tenantKey, source, WebSourceConfig.class);
    }

    private <T extends SourceConfig> T getSourceConfig(String tenantKey, String source, Class<T> type) {
        SourceConfig sourceConfig = getTenantConfig(tenantKey).sources().get(source);
        return type.isInstance(sourceConfig) ? type.cast(sourceConfig) : null;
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
        List<EventPublisherConfig> enabledSpecs = specs.stream().filter(EventPublisherConfig::isEnabled).toList();
        if (enabledSpecs.isEmpty()) {
            configByTenant.remove(tenantKey);
            return;
        }

        Map<String, SourceConfig> sources = mergeSources(tenantKey, enabledSpecs);
        configByTenant.put(tenantKey, new TenantDomainEventConfig(sources, getTransports(tenantKey, sources)));
        initSourceEventPublisher.publish(tenantKey, sources.values());
    }

    @Override
    protected boolean isLastValidSpecKept() {
        return false;
    }

    private TenantDomainEventConfig getTenantConfig(String tenantKey) {
        return configByTenant.getOrDefault(tenantKey, TenantDomainEventConfig.EMPTY);
    }

    private Map<String, SourceConfig> mergeSources(String tenantKey, List<EventPublisherConfig> specs) {
        Map<String, SourceConfig> sources = new LinkedHashMap<>();
        specs.stream()
            .map(EventPublisherConfig::getSources)
            .filter(Objects::nonNull)
            .flatMap(it -> it.entrySet().stream())
            .filter(it -> it.getValue() != null)
            .forEach(it -> sources.merge(it.getKey(), it.getValue(),
                (first, second) -> mergeSource(tenantKey, it.getKey(), first, second)));
        return sources;
    }

    private SourceConfig mergeSource(String tenantKey, String source, SourceConfig first, SourceConfig second) {
        if (!second.isEnabled()) {
            return first;
        }
        if (!first.isEnabled()) {
            return second;
        }
        if (first.getTransport() != null && second.getTransport() != null
            && !first.getTransport().equals(second.getTransport())) {
            log.error("[{}] Source {} has different transports in different files: {} is used, {} is ignored",
                tenantKey, source, first.getTransport(), second.getTransport());
        }

        SourceConfig merged;
        if (first instanceof DbSourceConfig firstDb && second instanceof DbSourceConfig secondDb) {
            merged = new DbSourceConfig(mergeDbFilters(firstDb.getFilter(), secondDb.getFilter()));
        } else if (first instanceof WebSourceConfig firstWeb && second instanceof WebSourceConfig secondWeb) {
            merged = new WebSourceConfig(
                join(firstWeb.getTransform(), secondWeb.getTransform()).toList(),
                join(firstWeb.getFilter(), secondWeb.getFilter()).toList(),
                join(firstWeb.getHeaders(), secondWeb.getHeaders()).collect(Collectors.toSet()));
        } else {
            log.error("[{}] Source {} has different types in different files, the first one is used", tenantKey, source);
            return first;
        }
        merged.setEnabled(true);
        merged.setTransport(ObjectUtils.firstNonNull(first.getTransport(), second.getTransport()));
        return merged;
    }

    private Filter mergeDbFilters(Filter first, Filter second) {
        if (first == null || second == null) {
            return ObjectUtils.firstNonNull(first, second);
        }
        Map<String, List<EntityFilter>> dsl = new HashMap<>();
        Stream.of(first, second)
            .map(Filter::getDsl)
            .filter(Objects::nonNull)
            .flatMap(it -> it.entrySet().stream())
            .filter(it -> it.getValue() != null)
            .forEach(it -> dsl.merge(it.getKey(), it.getValue(), (left, right) -> join(left, right).toList()));

        Filter merged = new Filter();
        merged.setKey(ObjectUtils.firstNonNull(first.getKey(), second.getKey()));
        merged.setDsl(dsl);
        return merged;
    }

    private <T> Stream<T> join(Collection<T> first, Collection<T> second) {
        return Stream.concat(
            Stream.ofNullable(first).flatMap(Collection::stream),
            Stream.ofNullable(second).flatMap(Collection::stream));
    }

    private Map<String, Transport> getTransports(String tenantKey, Map<String, SourceConfig> sources) {
        Map<String, Transport> transports = new HashMap<>();
        sources.forEach((source, config) -> {
            if (!config.isEnabled()) {
                return;
            }
            try {
                transports.put(source, applicationContext.getBean(config.getTransport(), Transport.class));
            } catch (Exception e) {
                log.error("[{}] Transport {} of source {} is not available", tenantKey, config.getTransport(), source, e);
            }
        });
        return transports;
    }

    private Optional<WebSourceConfig> getEnabledWebSource(String tenantKey) {
        return Optional.ofNullable(getWebSourceConfig(tenantKey, DefaultDomainEventSource.WEB.getCode()))
            .filter(SourceConfig::isEnabled);
    }

    public List<FilterConfig> getFilterListByTenant(String tenantKey) {
        return getEnabledWebSource(tenantKey).map(WebSourceConfig::getFilter).orElse(List.of());
    }

    public Set<String> getTenantHeaders(String tenantKey) {
        return getEnabledWebSource(tenantKey).map(WebSourceConfig::getHeaders).orElse(Set.of());
    }

    public String getOperationMapping(String tenantKey, String method, String url) {
        List<TransformMappingConfig> transformMappingConfigs = getEnabledWebSource(tenantKey)
            .map(WebSourceConfig::getTransform)
            .orElse(List.of());
        return getOperationByUrl(method, transformMappingConfigs.stream(), url);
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
    private record TenantDomainEventConfig(Map<String, SourceConfig> sources, Map<String, Transport> transports) {

        private static final TenantDomainEventConfig EMPTY = new TenantDomainEventConfig(Map.of(), Map.of());
    }
}
