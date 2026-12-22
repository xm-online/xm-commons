package com.icthh.xm.commons.domainevent.config;

import com.icthh.xm.commons.domainevent.config.event.InitSourceEventPublisher;
import com.icthh.xm.commons.domainevent.service.Transport;
import lombok.SneakyThrows;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.ApplicationContext;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A tenant with the only file domainevent.yml has the same sources as before domainevent/*.yml was supported.
 * Files *.expected.json were recorded on version 5.1.4, do not regenerate them from the current code.
 * <p>
 * Every change of the file gives the state that version 5.1.4 has after a restart with this file.
 */
public class DomainEventSingleFileCompatibilityUnitTest {

    private static final String TENANT = "TEST";
    private static final String PATH = "/config/tenants/" + TENANT + "/testEntity/domainevent.yml";
    private static final String DISABLED = "disabled";

    private final JsonMapper jsonMapper = JsonMapper.builder()
        .enable(SerializationFeature.INDENT_OUTPUT)
        .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
        .build();
    private XmDomainEventConfiguration configuration;

    @BeforeEach
    public void setUp() {
        ApplicationContext applicationContext = mock(ApplicationContext.class);
        when(applicationContext.getBean(anyString(), eq(Transport.class)))
            .thenAnswer(it -> mock(Transport.class, it.<String>getArgument(0)));
        configuration = new XmDomainEventConfiguration("testEntity", mock(InitSourceEventPublisher.class), applicationContext);
    }

    @ParameterizedTest
    @ValueSource(strings = {"db-all-operators", "web-all-fields", "web-default-fields", "web-null-fields", "several-sources", DISABLED})
    public void shouldHaveSameSources(String sample) {
        refresh(read(sample + ".yml"));
        assertSources(sample);
    }

    @Test
    public void shouldHaveNothingFromPreviousContent() {
        for (String sample : List.of("db-all-operators", "web-all-fields", "several-sources", "web-default-fields", DISABLED)) {
            refresh(read(sample + ".yml"));
            assertSources(sample);
        }
    }

    @Test
    public void shouldDisableAndRestoreSources() {
        for (String removed : new String[]{null, "", "--- \n", "sources: ["}) {
            refresh(read("web-all-fields.yml"));
            assertSources("web-all-fields");

            refresh(removed);
            assertSources(DISABLED);
        }
        refresh(read("db-all-operators.yml"));
        assertSources("db-all-operators");
    }

    private void refresh(String content) {
        configuration.onRefresh(PATH, content);
        configuration.refreshFinished(List.of(PATH));
    }

    private void assertSources(String sample) {
        assertEquals(read(sample + ".expected.json").strip(), jsonMapper.writeValueAsString(state()), sample);
    }

    private Map<String, Object> state() {
        Map<String, Object> state = new TreeMap<>();
        for (String source : List.of("db", "search", "lep", "web")) {
            state.put(source + " transport", transport(source));
        }
        for (String source : List.of("db", "search", "lep")) {
            state.put(source + " config", configuration.getDbSourceConfig(TENANT, source));
        }
        state.put("web filters", configuration.getFilterListByTenant(TENANT));
        state.put("web headers", new TreeSet<>(configuration.getTenantHeaders(TENANT)));
        for (String method : List.of("GET", "POST", "PUT", "DELETE")) {
            state.put("web operation " + method, configuration.getOperationMapping(TENANT, method, "/api/orders/1"));
        }
        return state;
    }

    private String transport(String source) {
        try {
            return configuration.getTransport(TENANT, source).toString();
        } catch (IllegalStateException e) {
            return "not configured";
        }
    }

    @SneakyThrows
    private String read(String name) {
        return IOUtils.resourceToString("/compatibility/" + name, StandardCharsets.UTF_8);
    }
}
