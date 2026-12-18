package com.icthh.xm.commons.logging.safe;

import ch.qos.logback.classic.AsyncAppender;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.PatternLayout;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.sift.MDCBasedDiscriminator;
import ch.qos.logback.classic.sift.SiftingAppender;
import ch.qos.logback.classic.spi.Configurator;
import ch.qos.logback.classic.spi.ConfiguratorRank;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.classic.util.ContextInitializer;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.joran.spi.JoranException;
import ch.qos.logback.core.read.ListAppender;
import ch.qos.logback.core.spi.ConfigurationEvent;
import ch.qos.logback.core.spi.FilterReply;
import ch.qos.logback.core.status.Status;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.Marker;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;
import java.util.stream.Stream;

import static ch.qos.logback.classic.spi.Configurator.ExecutionStatus.INVOKE_NEXT_IF_ANY;
import static ch.qos.logback.classic.spi.ConfiguratorRank.CUSTOM_TOP_PRIORITY;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.assertj.core.api.Assertions.tuple;

class XmSafeLoggingGuardUnitTest {

    private static final String GUARD_LOGGER = XmSafeLoggingGuard.class.getName();
    private static final String LIST = "<appender name=\"LIST\" class=\"ch.qos.logback.core.read.ListAppender\"/>";
    private static final String ROOT_TO_LIST = "<root level=\"INFO\"><appender-ref ref=\"LIST\"/></root>";
    private static final String SIFT = """
        <appender name="SIFT" class="ch.qos.logback.classic.sift.SiftingAppender">
          <discriminator><key>tenant</key><defaultValue>none</defaultValue></discriminator>
          <sift><appender name="FILE-${tenant}" class="ch.qos.logback.core.read.ListAppender"/></sift>
        </appender>
        """;
    private static final String ASYNC_TO_SIFT = """
        <appender name="ASYNC" class="ch.qos.logback.classic.AsyncAppender"><appender-ref ref="SIFT"/></appender>
        """;
    private static final String ASYNC_TO_LIST = """
        <appender name="ASYNC" class="ch.qos.logback.classic.AsyncAppender"><appender-ref ref="LIST"/></appender>
        """;

    private LoggerContext context;

    @BeforeEach
    void setUp() {
        context = new LoggerContext();
        context.setMDCAdapter(new LogbackMDCAdapter());
        XmSafeLoggingConfigurator configurator = new XmSafeLoggingConfigurator();
        configurator.setContext(context);
        assertThat(configurator.configure(context)).isEqualTo(INVOKE_NEXT_IF_ANY);
    }

    @AfterEach
    void tearDown() {
        context.getMDCAdapter().clear();
        context.stop();
    }

    @Test
    void configuratorIsLogbackServiceWithTopRank() {
        assertThat(ServiceLoader.load(Configurator.class))
            .hasAtLeastOneElementOfType(XmSafeLoggingConfigurator.class);
        assertThat(XmSafeLoggingConfigurator.class.getAnnotation(ConfiguratorRank.class).value())
            .isEqualTo(CUSTOM_TOP_PRIORITY);
    }

    @Test
    void logbackAutoConfigurationWrapsDefaultConsole() throws JoranException {
        LoggerContext autoConfigured = new LoggerContext();
        new ContextInitializer(autoConfigured).autoConfig();
        autoConfigured.start();

        assertThat(appenders(autoConfigured.getLogger(Logger.ROOT_LOGGER_NAME))).isNotEmpty()
            .allSatisfy(appender -> assertThat(appender).isInstanceOf(XmSafeAppenderWrapper.class));
        autoConfigured.stop();
    }

    @Test
    void wrapsAppenderFromConfiguration() {
        configure(LIST + ROOT_TO_LIST);

        assertThat(root().getAppender("LIST")).isInstanceOfSatisfying(XmSafeAppenderWrapper.class,
            wrapper -> assertThat(wrapper.getDelegate()).isInstanceOf(ListAppender.class));
    }

    @ParameterizedTest
    @MethodSource("configurationEndedEvents")
    void wrapsAppenderWhenConfigurationEnds(ConfigurationEvent event) {
        root().addAppender(listAppender("LIST"));

        context.fireConfigurationEvent(event);

        assertThat(root().getAppender("LIST")).isInstanceOf(XmSafeAppenderWrapper.class);
    }

    @Test
    void wrapsAppendersOfEveryLogger() {
        configure(LIST + "<logger name=\"probe\" additivity=\"false\"><appender-ref ref=\"LIST\"/></logger>"
            + "<root level=\"INFO\"/>");

        assertThat(context.getLogger("probe").getAppender("LIST")).isInstanceOf(XmSafeAppenderWrapper.class);
    }

    @Test
    void logsWrappedAppender() {
        configure(LIST + ROOT_TO_LIST);

        assertThat(guardEvents()).extracting(ILoggingEvent::getLevel, ILoggingEvent::getFormattedMessage)
            .containsExactly(tuple(Level.INFO, "Wrapped appender [LIST] (ch.qos.logback.core.read.ListAppender)"
                + " of logger [ROOT] into XmSafeAppenderWrapper"));
    }

    @Test
    void wrapNoticeHasGuardAsCaller() {
        configure(LIST + ROOT_TO_LIST);

        assertThat(guardEvents()).singleElement()
            .satisfies(event -> assertThat(event.getCallerData()[0].getClassName()).isEqualTo(GUARD_LOGGER));
    }

    @Test
    void logsWrappedAppenderWhileLoggingIsSuppressed() {
        context.addTurboFilter(denyAll());

        configure(LIST + ROOT_TO_LIST);

        assertThat(guardEvents()).hasSize(1);
    }

    @Test
    void skipsWrapNoticeWhenGuardLoggerIsAboveInfo() {
        configure(LIST + "<logger name=\"" + GUARD_LOGGER + "\" level=\"WARN\"/>" + ROOT_TO_LIST);

        assertThat(guardEvents()).isEmpty();
    }

    @Test
    void wrapsAgainAfterStopAndReset() {
        configure(LIST + ROOT_TO_LIST);
        context.stop();
        context.reset();

        configure(LIST + ROOT_TO_LIST);

        assertThat(root().getAppender("LIST")).isInstanceOf(XmSafeAppenderWrapper.class);
    }

    @Test
    void resetStopsWrappedAppender() {
        configure(LIST + ROOT_TO_LIST);
        ListAppender<ILoggingEvent> list = rootList();

        context.reset();

        assertThat(list.isStarted()).isFalse();
    }

    @Test
    void wrapsAppenderAttachedBeforeStart() {
        root().addAppender(listAppender("LIST"));

        context.start();

        assertThat(root().getAppender("LIST")).isInstanceOf(XmSafeAppenderWrapper.class);
    }

    @Test
    void wrapsAppenderAttachedAfterResetBeforeStart() {
        context.reset();
        root().addAppender(listAppender("LIST"));

        context.start();

        assertThat(root().getAppender("LIST")).isInstanceOf(XmSafeAppenderWrapper.class);
    }

    @Test
    void wrapsAppenderOnce() {
        configure(LIST + ROOT_TO_LIST);
        context.start();
        configure("");

        assertThat(appenders(root())).singleElement().isInstanceOfSatisfying(XmSafeAppenderWrapper.class,
            wrapper -> assertThat(wrapper.getDelegate()).isInstanceOf(ListAppender.class));
        assertThat(guardEvents()).hasSize(1);
    }

    @Test
    void replacesLineBreaksInMessageAndStringArguments() {
        configure(LIST + ROOT_TO_LIST);

        probe().info("forged\r\nline {} {}", "arg\nvalue", 5);

        ILoggingEvent event = lastProbeEvent();
        assertThat(event.getFormattedMessage()).isEqualTo("forged line arg value 5");
        assertThat(event.getMessage()).isEqualTo("forged line {} {}");
        assertThat(event.getArgumentArray()).containsExactly("arg value", 5);
    }

    @Test
    void replacesLineBreaksInMdc() {
        configure(LIST + ROOT_TO_LIST);

        context.getMDCAdapter().put("user\nid", "a\r\nb");
        probe().info("message");

        assertThat(lastProbeEvent().getMDCPropertyMap()).containsExactly(entry("user id", "a b"));
        assertThat(lastProbeEvent().getMdc()).containsExactly(entry("user id", "a b"));
    }

    @Test
    void replacesLineBreaksInMdcKey() {
        configure(LIST + ROOT_TO_LIST);

        context.getMDCAdapter().put("user\nid", "plain");
        probe().info("message");

        assertThat(lastProbeEvent().getMDCPropertyMap()).containsExactly(entry("user id", "plain"));
    }

    @Test
    void replacesLineBreaksInKeyValuePairs() {
        configure(LIST + ROOT_TO_LIST);

        probe().atInfo().addKeyValue("k\ney", "v\nalue").addKeyValue("count", 3).log("message");

        assertThat(lastProbeEvent().getKeyValuePairs()).extracting(pair -> pair.key, pair -> pair.value)
            .containsExactly(tuple("k ey", "v alue"), tuple("count", 3));
    }

    @Test
    void replacesLineBreaksInExceptionMessages() {
        configure(LIST + ROOT_TO_LIST);
        IllegalStateException error = new IllegalStateException("bad\r\ninput", new IllegalArgumentException("cause\nline"));
        error.addSuppressed(new RuntimeException("suppressed\nline"));

        probe().error("failed", error);

        IThrowableProxy proxy = lastProbeEvent().getThrowableProxy();
        assertThat(proxy.getClassName()).isEqualTo(IllegalStateException.class.getName());
        assertThat(proxy.getMessage()).isEqualTo("bad input");
        assertThat(proxy.getCause().getMessage()).isEqualTo("cause line");
        assertThat(proxy.getSuppressed()).extracting(IThrowableProxy::getMessage).containsExactly("suppressed line");
        assertThat(ThrowableProxyUtil.asString(proxy)).startsWith("java.lang.IllegalStateException: bad input");
    }

    @Test
    void replacesLineBreaksInExceptionToString() {
        configure(LIST + ROOT_TO_LIST);

        probe().error("failed", new IllegalStateException("bad input") {
            @Override
            public String toString() {
                return "custom\r\nforged";
            }
        });

        IThrowableProxy proxy = lastProbeEvent().getThrowableProxy();
        assertThat(proxy.getOverridingMessage()).isEqualTo("custom forged");
        assertThat(ThrowableProxyUtil.asString(proxy)).startsWith("custom forged" + System.lineSeparator());
    }

    @Test
    void layoutRendersOneLine() {
        configure(LIST + ROOT_TO_LIST);
        PatternLayout layout = new PatternLayout();
        layout.setContext(context);
        layout.setPattern("%msg|%X{k}|%kvp");
        layout.start();

        context.getMDCAdapter().put("k", "mdc\nvalue");
        probe().atInfo().addKeyValue("kv", "pair\r\nvalue").log("forged\nline {}", "arg\rvalue");

        assertThat(layout.doLayout(lastProbeEvent())).isEqualTo("forged line arg value|mdc value|kv=\"pair value\"");
    }

    @Test
    void sanitizesEventsQueuedByAsyncAppender() {
        configure(LIST + ASYNC_TO_LIST + "<root level=\"INFO\"><appender-ref ref=\"ASYNC\"/></root>");
        XmSafeAppenderWrapper wrapper = (XmSafeAppenderWrapper) root().getAppender("ASYNC");
        AsyncAppender async = (AsyncAppender) wrapper.getDelegate();
        ListAppender<ILoggingEvent> list = (ListAppender<ILoggingEvent>) async.getAppender("LIST");

        context.getMDCAdapter().put("k", "a\nb");
        probe().info("forged\nline");
        context.getMDCAdapter().clear();
        async.stop();

        ILoggingEvent event = probeEvents(list).getLast();
        assertThat(event.getFormattedMessage()).isEqualTo("forged line");
        assertThat(event.getMDCPropertyMap()).containsExactly(entry("k", "a b"));
    }

    @Test
    void removesSiftingAppender() {
        configure(LIST + SIFT + "<root level=\"INFO\"><appender-ref ref=\"SIFT\"/><appender-ref ref=\"LIST\"/></root>");

        assertThat(root().getAppender("SIFT")).isNull();
        assertThat(appenders(root())).extracting(Appender::getName).containsExactly("LIST");
    }

    @Test
    void stopsRemovedSiftingAppender() {
        List<ListAppender<ILoggingEvent>> tenantAppenders = new ArrayList<>();
        root().addAppender(siftingAppender(tenantAppenders));
        probe().info("builds the appender of the default tenant");

        context.start();

        assertThat(appenders(root())).isEmpty();
        assertThat(tenantAppenders).singleElement()
            .satisfies(appender -> assertThat(appender.isStarted()).isFalse());
    }

    @Test
    void removesSiftingAppenderNestedInAsyncAppender() {
        configure(LIST + SIFT + ASYNC_TO_SIFT
            + "<root level=\"INFO\"><appender-ref ref=\"ASYNC\"/><appender-ref ref=\"LIST\"/></root>");

        XmSafeAppenderWrapper wrapper = (XmSafeAppenderWrapper) root().getAppender("ASYNC");
        assertThat(((AsyncAppender) wrapper.getDelegate()).getAppender("SIFT")).isNull();
    }

    @Test
    void removesSiftingAppenderInsideWrappedAsyncAppender() {
        SiftingAppender sifting = siftingAppender(new ArrayList<>());
        AsyncAppender async = new AsyncAppender();
        async.setContext(context);
        async.setName("ASYNC");
        async.addAppender(sifting);
        async.start();
        root().addAppender(new XmSafeAppenderWrapper(async));

        context.start();

        assertThat(async.getAppender("SIFT")).isNull();
        async.stop();
    }

    @Test
    void reportsRemovedSiftingAppenderAsConfigurationError() {
        configure(SIFT + "<root level=\"INFO\"><appender-ref ref=\"SIFT\"/></root>");

        assertThat(errorStatuses()).anySatisfy(message ->
            assertThat(message).contains("[SIFT]").contains("CVE-2026-19880"));
    }

    @Test
    void logsRemovedSiftingAppender() {
        configure(LIST + SIFT + "<root level=\"INFO\"><appender-ref ref=\"SIFT\"/><appender-ref ref=\"LIST\"/></root>");

        assertThat(guardEvents()).extracting(ILoggingEvent::getLevel, ILoggingEvent::getFormattedMessage)
            .contains(tuple(Level.ERROR, "Removed appender [SIFT] (ch.qos.logback.classic.sift.SiftingAppender)"
                + " of [ROOT]: SiftingAppender is not allowed, see CVE-2026-19880"));
    }

    private static Stream<ConfigurationEvent> configurationEndedEvents() {
        return Stream.of(ConfigurationEvent.newConfigurationEndedSuccessfullyEvent(null),
            ConfigurationEvent.newPartialConfigurationEndedSuccessfullyEvent(null),
            ConfigurationEvent.newConfigurationEndedWithXMLParsingErrorsEvent(null));
    }

    private void configure(String body) {
        JoranConfigurator configurator = new JoranConfigurator();
        configurator.setContext(context);
        String xml = "<configuration>" + body + "</configuration>";
        try {
            configurator.doConfigure(new ByteArrayInputStream(xml.getBytes(UTF_8)));
        } catch (JoranException e) {
            throw new IllegalStateException(e);
        }
    }

    private Logger root() {
        return context.getLogger(Logger.ROOT_LOGGER_NAME);
    }

    private Logger probe() {
        return context.getLogger("probe");
    }

    private static List<Appender<ILoggingEvent>> appenders(Logger logger) {
        List<Appender<ILoggingEvent>> appenders = new ArrayList<>();
        logger.iteratorForAppenders().forEachRemaining(appenders::add);
        return appenders;
    }

    private ListAppender<ILoggingEvent> rootList() {
        return (ListAppender<ILoggingEvent>) ((XmSafeAppenderWrapper) root().getAppender("LIST")).getDelegate();
    }

    private List<ILoggingEvent> guardEvents() {
        return rootList().list.stream().filter(event -> GUARD_LOGGER.equals(event.getLoggerName())).toList();
    }

    private ILoggingEvent lastProbeEvent() {
        return probeEvents(rootList()).getLast();
    }

    private static List<ILoggingEvent> probeEvents(ListAppender<ILoggingEvent> appender) {
        return appender.list.stream().filter(event -> "probe".equals(event.getLoggerName())).toList();
    }

    private List<String> errorStatuses() {
        return context.getStatusManager().getCopyOfStatusList().stream()
            .filter(status -> status.getLevel() == Status.ERROR)
            .map(Status::getMessage)
            .toList();
    }

    private ListAppender<ILoggingEvent> listAppender(String name) {
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.setContext(context);
        appender.setName(name);
        appender.start();
        return appender;
    }

    private SiftingAppender siftingAppender(List<ListAppender<ILoggingEvent>> tenantAppenders) {
        MDCBasedDiscriminator discriminator = new MDCBasedDiscriminator();
        discriminator.setKey("tenant");
        discriminator.setDefaultValue("none");
        discriminator.start();
        SiftingAppender sifting = new SiftingAppender();
        sifting.setContext(context);
        sifting.setName("SIFT");
        sifting.setDiscriminator(discriminator);
        sifting.setAppenderFactory((appenderContext, value) -> {
            ListAppender<ILoggingEvent> appender = listAppender(value);
            tenantAppenders.add(appender);
            return appender;
        });
        sifting.start();
        return sifting;
    }

    private static TurboFilter denyAll() {
        return new TurboFilter() {
            @Override
            public FilterReply decide(Marker marker, Logger logger, Level level, String format, Object[] params,
                                      Throwable t) {
                return FilterReply.DENY;
            }
        };
    }
}
