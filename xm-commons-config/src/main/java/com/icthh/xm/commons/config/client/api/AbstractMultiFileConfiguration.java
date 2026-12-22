package com.icthh.xm.commons.config.client.api;

import com.icthh.xm.commons.tenant.YamlMapperUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.util.AntPathMatcher;
import tools.jackson.databind.ObjectMapper;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Base for a tenant yml specification that is located in {spec}.yml and, optionally, in {spec}/*.yml.
 * <p>
 * Files of one tenant are refreshed one by one: a commit can add some of them, change others and delete the rest.
 * So {@link #onRefresh} only remembers the content of a single file, and the state of the tenant is rebuilt once,
 * from all its files, in {@link #refreshFinished}.
 *
 * @param <S> type of the content of a single file
 */
@Slf4j
public abstract class AbstractMultiFileConfiguration<S> implements RefreshableConfiguration {

    private static final String TENANT_NAME = "tenant";

    private final AntPathMatcher matcher = new AntPathMatcher();
    private final ObjectMapper ymlMapper = YamlMapperUtils.yamlDefaultMapper();

    private final Class<S> specType;
    private final String filePattern;
    private final String folderPattern;

    // tenantKey -> file path -> file content
    private final Map<String, Map<String, S>> specsByTenant = new ConcurrentHashMap<>();

    /**
     * @param specType type of the content of a single file
     * @param specPath path of the specification without extension, e.g. /config/tenants/{tenant}/entity/topic-consumers
     */
    protected AbstractMultiFileConfiguration(Class<S> specType, String specPath) {
        this.specType = specType;
        this.filePattern = specPath + ".yml";
        this.folderPattern = specPath + "/*.yml";
    }

    @Override
    public boolean isListeningConfiguration(String updatedKey) {
        return isMainFile(updatedKey) || matcher.match(folderPattern, updatedKey);
    }

    @Override
    public void onRefresh(String updatedKey, String config) {
        Map<String, S> specs = specsByTenant.computeIfAbsent(extractTenant(updatedKey), key -> new ConcurrentHashMap<>());
        if (StringUtils.isEmpty(config)) {
            specs.remove(updatedKey);
            return;
        }

        S spec = readSpec(updatedKey, config);
        if (spec != null) {
            specs.put(updatedKey, spec);
        } else if (!isLastValidSpecKept()) {
            specs.remove(updatedKey);
        }
    }

    @Override
    public void refreshFinished(Collection<String> paths) {
        paths.stream()
            .filter(this::isListeningConfiguration)
            .map(this::extractTenant)
            .distinct()
            .forEach(this::updateTenant);
    }

    /**
     * Called once per refresh for every tenant that has a changed, added or deleted file.
     *
     * @param tenantKey tenant key
     * @param specs     content of all current files of the tenant: {spec}.yml goes first, then {spec}/*.yml ordered
     *                  by path; empty when the tenant has no files left
     */
    protected abstract void onTenantSpecsChanged(String tenantKey, List<S> specs);

    /**
     * @return true to use the previous content of a file when its new content can not be read, false to drop the file
     */
    protected abstract boolean isLastValidSpecKept();

    private void updateTenant(String tenantKey) {
        try {
            onTenantSpecsChanged(tenantKey, getOrderedSpecs(tenantKey));
        } catch (Exception e) {
            log.error("[{}] Error updating {} by configuration files", tenantKey, specType.getSimpleName(), e);
        }
    }

    private List<S> getOrderedSpecs(String tenantKey) {
        Comparator<String> mainFileFirst = Comparator.comparing(path -> !isMainFile(path));
        return specsByTenant.getOrDefault(tenantKey, Map.of()).entrySet().stream()
            .sorted(Map.Entry.comparingByKey(mainFileFirst.thenComparing(Comparator.naturalOrder())))
            .map(Map.Entry::getValue)
            .toList();
    }

    private S readSpec(String updatedKey, String config) {
        try {
            S spec = ymlMapper.readValue(config, specType);
            if (spec == null) {
                log.warn("Skip processing of configuration: [{}]. Specification is null", updatedKey);
            }
            return spec;
        } catch (Exception e) {
            log.error("Error reading {} from path: {}", specType.getSimpleName(), updatedKey, e);
            return null;
        }
    }

    private boolean isMainFile(String path) {
        return matcher.match(filePattern, path);
    }

    private String extractTenant(String path) {
        String pattern = isMainFile(path) ? filePattern : folderPattern;
        return matcher.extractUriTemplateVariables(pattern, path).get(TENANT_NAME);
    }
}
