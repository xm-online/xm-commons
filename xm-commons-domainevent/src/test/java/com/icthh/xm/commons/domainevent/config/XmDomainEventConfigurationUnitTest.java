package com.icthh.xm.commons.domainevent.config;

import com.icthh.xm.commons.domainevent.config.event.InitSourceEventPublisher;
import com.icthh.xm.commons.domainevent.service.Transport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationContext;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class XmDomainEventConfigurationUnitTest {

    public static final String APP_NAME = "testEntity";
    public static final String TENANT = "TEST";
    public static final String UPDATE_KEY = "/config/tenants/" + TENANT + "/testEntity/domainevent.yml";
    private static final String FOLDER = "/config/tenants/" + TENANT + "/testEntity/domainevent/";
    private XmDomainEventConfiguration xmDomainEventConfiguration;

    @Mock
    private InitSourceEventPublisher initSourceEventPublisher;

    @Mock
    private ApplicationContext applicationContext;


    @BeforeEach
    public void init() {
        MockitoAnnotations.initMocks(this);

        xmDomainEventConfiguration = new XmDomainEventConfiguration(APP_NAME,
            initSourceEventPublisher,
            applicationContext);
    }

    @Test
    public void shouldListenToCorrectPath() {
        String correctConfigPath = "/config/tenants/{tenant}/" + APP_NAME + "/domainevent.yml";
        boolean result = xmDomainEventConfiguration.isListeningConfiguration(correctConfigPath);
        assertTrue(result);
    }

    @Test
    public void shouldNotListenToWrongPath() {
        String correctConfigPath = "/config/tenants/{tenant}/" + APP_NAME + "/wrong-domainevent.yml";
        boolean result = xmDomainEventConfiguration.isListeningConfiguration(correctConfigPath);
        assertFalse(result);
    }

    @Test
    public void shouldInitEnabledConfig() {
        String enabledConfig = readConfigFile("/enabledDomainEvents.yml");
        refresh(UPDATE_KEY, enabledConfig);
        DbSourceConfig db = xmDomainEventConfiguration.getDbSourceConfig(TENANT, "DB");
        assertNotNull(db);
        verify(initSourceEventPublisher, times(1)).publish(eq(TENANT), any());
    }

    @Test
    public void shouldNotInitDisabledConfig() {
        String disabledConfig = readConfigFile("/disabledDomainEvents.yml");
        refresh(UPDATE_KEY, disabledConfig);
        DbSourceConfig db = xmDomainEventConfiguration.getDbSourceConfig(TENANT, "DB");
        assertNull(db);
        verify(initSourceEventPublisher, never()).publish(eq(TENANT), any());
    }

    @Test
    public void shouldReturnNull_forNotFountConfig() {
        String enabledConfig = readConfigFile("/enabledDomainEvents.yml");
        String configSource = "DB";
        refresh(UPDATE_KEY, enabledConfig);
        DbSourceConfig db = xmDomainEventConfiguration.getDbSourceConfig(TENANT, configSource);
        assertNotNull(db);
        String disabledConfig = readConfigFile("/disabledDomainEvents.yml");
        refresh(UPDATE_KEY, disabledConfig);

        DbSourceConfig result = xmDomainEventConfiguration.getDbSourceConfig(TENANT, configSource);
        assertNull(result);
    }

    @Test
    public void shouldInitConfig() {
        String enabledConfig = readConfigFile("/enabledDomainEvents.yml");
        refresh(UPDATE_KEY, enabledConfig);
        DbSourceConfig dbSourceConfig = xmDomainEventConfiguration.getDbSourceConfig(TENANT, "DB");
        assertNotNull(dbSourceConfig);
        assertEquals("outboxTransport", dbSourceConfig.getTransport());
        assertTrue(dbSourceConfig.isEnabled());

        WebSourceConfig webSourceConfig = xmDomainEventConfiguration.getWebSourceConfig(TENANT, "WEB");
        assertNotNull(webSourceConfig);
        assertEquals("outboxTransport", webSourceConfig.getTransport());
        assertFalse(webSourceConfig.isEnabled());

        SourceConfig nonExistentConfig = xmDomainEventConfiguration.getDbSourceConfig(TENANT, "nonExistentConfig");
        assertNull(nonExistentConfig);
    }

    @Test
    public void shouldGetOperationMappingConfig() {
        String enabledConfig = readConfigFile("/mappingDomainEvents.yml");
        refresh(UPDATE_KEY, enabledConfig);

        String url = APP_NAME + "/api/xm-entities/123/states/FINISH";
        String operationMapping = xmDomainEventConfiguration.getOperationMapping(TENANT, "PUT", url);
        assertNotNull(operationMapping);
        assertEquals("statechange id: 123 to: FINISH", operationMapping);
    }

    @Test
    public void shouldGetOperationWithDefaultValue() {
        String url = "/api/xm-entities/123/states/FINISH";
        String operationMapping = xmDomainEventConfiguration.getOperationMapping(TENANT, "DELETE", url);
        assertNotNull(operationMapping);
        assertEquals("xm-entities deleted", operationMapping);
    }

    @Test
    public void shouldListenToFilesInFolder() {
        assertTrue(xmDomainEventConfiguration.isListeningConfiguration(FOLDER + "a.yml"));
        assertFalse(xmDomainEventConfiguration.isListeningConfiguration(FOLDER + "nested/a.yml"));
        assertFalse(xmDomainEventConfiguration.isListeningConfiguration(FOLDER + "a.json"));
    }

    @Test
    public void shouldApplyBatchOnceWhenRefreshFinished() {
        xmDomainEventConfiguration.onRefresh(FOLDER + "b.yml", dbSource("kafka", "B"));
        xmDomainEventConfiguration.onRefresh(FOLDER + "a.yml", dbSource("kafka", "A"));
        xmDomainEventConfiguration.onRefresh(UPDATE_KEY, dbSource("kafka", "MAIN"));
        assertTrue(dbFilterKeys().isEmpty());

        xmDomainEventConfiguration.refreshFinished(List.of(FOLDER + "b.yml", FOLDER + "a.yml", UPDATE_KEY));

        assertEquals(List.of("MAIN", "A", "B"), dbFilterKeys());
        verify(initSourceEventPublisher, times(1)).publish(eq(TENANT), any());
    }

    @Test
    public void shouldUpdateAndDeleteSingleFileWithoutLosingOthers() {
        refresh(UPDATE_KEY, dbSource("kafka", "MAIN"));
        refresh(FOLDER + "a.yml", dbSource("kafka", "A"));
        refresh(FOLDER + "b.yml", dbSource("kafka", "B"));

        refresh(FOLDER + "a.yml", dbSource("kafka", "A2"));
        assertEquals(List.of("MAIN", "A2", "B"), dbFilterKeys());

        refresh(UPDATE_KEY, null);
        assertEquals(List.of("A2", "B"), dbFilterKeys());

        refresh(FOLDER + "a.yml", "");
        refresh(FOLDER + "b.yml", null);
        assertTrue(dbFilterKeys().isEmpty());
        assertNull(xmDomainEventConfiguration.getDbSourceConfig(TENANT, "db"));
    }

    @Test
    public void shouldDropOnlyBrokenOrDisabledFile() {
        refresh(UPDATE_KEY, dbSource("kafka", "MAIN"));
        refresh(FOLDER + "a.yml", dbSource("kafka", "A"));

        refresh(FOLDER + "a.yml", "sources: [");
        assertEquals(List.of("MAIN"), dbFilterKeys());

        refresh(FOLDER + "a.yml", dbSource("kafka", "A"));
        refresh(UPDATE_KEY, dbSource("kafka", "MAIN").replaceFirst("enabled: true", "enabled: false"));
        assertEquals(List.of("A"), dbFilterKeys());
    }

    @Test
    public void shouldTakeTransportFromFirstFileAndClearItWhenFilesAreDeleted() {
        Transport kafka = mock(Transport.class);
        Transport outbox = mock(Transport.class);
        when(applicationContext.getBean("kafka", Transport.class)).thenReturn(kafka);
        when(applicationContext.getBean("outbox", Transport.class)).thenReturn(outbox);

        refresh(FOLDER + "a.yml", dbSource("kafka", "A"));
        assertSame(kafka, xmDomainEventConfiguration.getTransport(TENANT, "db"));

        refresh(UPDATE_KEY, dbSource("outbox", "MAIN"));
        assertSame(outbox, xmDomainEventConfiguration.getTransport(TENANT, "db"));

        refresh(UPDATE_KEY, null);
        assertSame(kafka, xmDomainEventConfiguration.getTransport(TENANT, "db"));

        refresh(FOLDER + "a.yml", null);
        assertThrows(IllegalStateException.class, () -> xmDomainEventConfiguration.getTransport(TENANT, "db"));
    }

    @Test
    public void shouldJoinWebSourcesAndForgetThemWhenFileIsDeleted() {
        refresh(UPDATE_KEY, webSource("MAIN", "x-main"));
        refresh(FOLDER + "a.yml", webSource("A", "x-a"));

        assertEquals(List.of("MAIN", "A"), webFilterKeys());
        assertEquals(Set.of("x-main", "x-a"), xmDomainEventConfiguration.getTenantHeaders(TENANT));
        assertEquals("operation A", xmDomainEventConfiguration.getOperationMapping(TENANT, "GET", "/api/A"));

        refresh(FOLDER + "a.yml", null);

        assertEquals(List.of("MAIN"), webFilterKeys());
        assertEquals(Set.of("x-main"), xmDomainEventConfiguration.getTenantHeaders(TENANT));
        assertEquals("A viewed", xmDomainEventConfiguration.getOperationMapping(TENANT, "GET", "/api/A"));
    }

    @Test
    public void shouldJoinDbFiltersOfDifferentTablesAndKeepFirstKeyAndFileContent() {
        refresh(UPDATE_KEY, dbSource("kafka", "MAIN"));
        refresh(FOLDER + "a.yml", dbSource("kafka", "A").replace("xm_entity", "link"));
        refresh(FOLDER + "b.yml", dbSource("kafka", "B"));
        refresh(FOLDER + "b.yml", dbSource("kafka", "B"));

        DbSourceConfig db = xmDomainEventConfiguration.getDbSourceConfig(TENANT, "db");

        assertTrue(db.isEnabled());
        assertEquals("kafka", db.getTransport());
        assertEquals("source_MAIN", db.getFilter().getKey());
        assertEquals(List.of("MAIN", "B"), dbFilterKeys());
        assertEquals(List.of("A"), db.getFilter().getDsl().get("link").stream().map(EntityFilter::getKey).toList());
    }

    @Test
    public void shouldNotRepeatSameFiltersAndIgnoreEmptyValues() {
        refresh(UPDATE_KEY, dbSource("kafka", "SAME"));
        refresh(FOLDER + "a.yml", dbSource("kafka", "SAME"));
        refresh(FOLDER + "b.yml", "enabled: true\nsources:\n");
        refresh(FOLDER + "c.yml", "enabled: true\nsources:\n  db:\n");
        refresh(FOLDER + "d.yml", "enabled: true\nsources: {db: {type: db, enabled: true, transport: kafka}}");
        refresh(FOLDER + "e.yml", "enabled: true\nsources: {db: {type: db, enabled: true, filter: {key: E, dsl: {xm_entity: }}}}");
        refresh(FOLDER + "f.yml", "enabled: true\nsources: {web: {type: web, enabled: true, filter: , headers: }}");
        refresh(FOLDER + "g.yml", webSource("G", "x-g"));

        assertEquals(List.of("SAME"), dbFilterKeys());
        assertEquals(List.of("G"), webFilterKeys());
        assertEquals(Set.of("x-g"), xmDomainEventConfiguration.getTenantHeaders(TENANT));
    }

    private void refresh(String path, String config) {
        xmDomainEventConfiguration.onRefresh(path, config);
        xmDomainEventConfiguration.refreshFinished(List.of(path));
    }

    private List<String> dbFilterKeys() {
        DbSourceConfig db = xmDomainEventConfiguration.getDbSourceConfig(TENANT, "db");
        return db == null ? List.of() : db.getFilter().getDsl().get("xm_entity").stream().map(EntityFilter::getKey).toList();
    }

    private List<String> webFilterKeys() {
        return xmDomainEventConfiguration.getFilterListByTenant(TENANT).stream().map(FilterConfig::getKey).toList();
    }

    private String dbSource(String transport, String filterKey) {
        return """
            enabled: true
            sources:
              db:
                type: db
                enabled: true
                transport: %1$s
                filter:
                  key: source_%2$s
                  dsl:
                    xm_entity:
                      - key: %2$s
            """.formatted(transport, filterKey);
    }

    private String webSource(String key, String header) {
        return """
            enabled: true
            sources:
              web:
                type: web
                enabled: true
                transport: kafka
                headers: [ %2$s ]
                filter:
                  - key: %1$s
                transform:
                  - operationName: operation %1$s
                    urlPattern: /api/%1$s
                    httpOperation: [ GET ]
            """.formatted(key, header);
    }

    private String readConfigFile(String path) {
        return new BufferedReader(new InputStreamReader(this.getClass().getResourceAsStream(path)))
            .lines().collect(Collectors.joining("\n"));
    }
}
