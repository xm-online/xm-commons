package com.icthh.xm.commons.logging.configurable;

import ch.qos.logback.classic.AsyncAppender;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.ConsoleAppender;
import ch.qos.logback.core.encoder.LayoutWrappingEncoder;
import ch.qos.logback.core.read.ListAppender;
import com.icthh.xm.commons.logging.config.LoggingConfig.MaskingLogConfiguration;
import com.icthh.xm.commons.logging.config.LoggingConfigService;
import com.icthh.xm.commons.logging.safe.XmSafeAppenderWrapper;
import com.icthh.xm.commons.logging.util.MaskingAsyncAppender;
import com.icthh.xm.commons.logging.util.MaskingLayout;
import com.icthh.xm.commons.logging.util.MaskingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LogMaskingConfigurationUnitTest {

    private LoggerContext loggerContext;
    private Logger root;
    private MaskingAsyncAppender maskingAppender;
    private ListAppender<ILoggingEvent> child;
    private LoggingConfigService loggingConfigService;
    private List<Appender<ILoggingEvent>> savedAppenders;

    /**
     * LogMaskingConfiguration works on the logback context of LoggerFactory; its ROOT appenders are replaced for the
     * test and restored afterwards.
     */
    @BeforeEach
    void setUp() {
        loggerContext = (LoggerContext) LoggerFactory.getILoggerFactory();
        root = loggerContext.getLogger(Logger.ROOT_LOGGER_NAME);
        savedAppenders = rootAppenders();
        savedAppenders.forEach(root::detachAppender);
        child = listAppender();
        maskingAppender = new MaskingAsyncAppender();
        maskingAppender.setName("STDOUT_JSON");
        maskingAppender.setContext(loggerContext);
        maskingAppender.addAppender(child);
        maskingAppender.start();
        root.addAppender(maskingAppender);
        loggingConfigService = service(true);
    }

    @AfterEach
    void tearDown() {
        rootAppenders().forEach(appender -> {
            root.detachAppender(appender);
            appender.stop();
        });
        savedAppenders.forEach(root::addAppender);
    }

    @Test
    void injectsServiceIntoMaskingAsyncAppenderOnRoot() {
        configure(loggingConfigService);

        assertThat(rootAppenders()).containsExactly(maskingAppender);
        loggerContext.getLogger("probe").info("call api_key=K-SECRET barcode=BC-1");
        maskingAppender.stop();

        assertThat(probeEvents(child)).extracting(ILoggingEvent::getFormattedMessage)
            .containsExactly("call api_key=******** barcode=BC-1");
    }

    @Test
    void secondConfigurationUpdatesService() {
        configure(service(false));
        configure(loggingConfigService);

        assertThat(rootAppenders()).containsExactly(maskingAppender);
        loggerContext.getLogger("probe").info("call api_key=K-SECRET");
        maskingAppender.stop();
        assertThat(probeEvents(child)).extracting(ILoggingEvent::getFormattedMessage).containsExactly("call api_key=********");
    }

    @Test
    void leavesPlainAsyncAppenderUnchanged() {
        root.detachAndStopAllAppenders();
        ListAppender<ILoggingEvent> list = listAppender();
        AsyncAppender asyncAppender = new AsyncAppender();
        asyncAppender.setContext(loggerContext);
        asyncAppender.addAppender(list);
        asyncAppender.start();
        root.addAppender(asyncAppender);

        configure(loggingConfigService);

        assertThat(rootAppenders()).containsExactly(asyncAppender);
        loggerContext.getLogger("probe").info("call api_key=K-SECRET");
        asyncAppender.stop();
        assertThat(probeEvents(list)).extracting(ILoggingEvent::getFormattedMessage).containsExactly("call api_key=K-SECRET");
    }

    @Test
    void leavesOtherAppendersUnchanged() {
        root.detachAndStopAllAppenders();
        ListAppender<ILoggingEvent> plain = listAppender();
        root.addAppender(plain);

        configure(loggingConfigService);

        assertThat(rootAppenders()).containsExactly(plain);
    }

    @Test
    void wrapsLayoutOfSynchronousAppender() {
        root.detachAndStopAllAppenders();
        ConsoleAppender<ILoggingEvent> console = consoleAppender();
        root.addAppender(console);

        configure(loggingConfigService);

        assertThat(rootAppenders()).containsExactly(console);
        assertThat(((LayoutWrappingEncoder<ILoggingEvent>) console.getEncoder()).getLayout())
            .isInstanceOf(MaskingLayout.class);
    }

    @Test
    void wrapsLayoutOfSynchronousAppenderInsideXmSafeAppenderWrapper() {
        root.detachAndStopAllAppenders();
        ConsoleAppender<ILoggingEvent> console = consoleAppender();
        root.addAppender(new XmSafeAppenderWrapper(console));

        configure(loggingConfigService);

        assertThat(((LayoutWrappingEncoder<ILoggingEvent>) console.getEncoder()).getLayout())
            .isInstanceOf(MaskingLayout.class);
    }

    @Test
    void injectsServiceIntoMaskingAsyncAppenderInsideXmSafeAppenderWrapper() {
        root.detachAppender(maskingAppender);
        root.addAppender(new XmSafeAppenderWrapper(maskingAppender));

        configure(loggingConfigService);

        loggerContext.getLogger("probe").info("call api_key=K-SECRET barcode=BC-1");
        maskingAppender.stop();
        assertThat(probeEvents(child)).extracting(ILoggingEvent::getFormattedMessage)
            .containsExactly("call api_key=******** barcode=BC-1");
    }

    private void configure(LoggingConfigService service) {
        new LogMaskingConfiguration(service);
    }

    private ConsoleAppender<ILoggingEvent> consoleAppender() {
        ConsoleAppender<ILoggingEvent> console = new ConsoleAppender<>();
        console.setContext(loggerContext);
        PatternLayoutEncoder encoder = new PatternLayoutEncoder();
        encoder.setContext(loggerContext);
        encoder.setPattern("%msg%n");
        encoder.start();
        console.setEncoder(encoder);
        console.start();
        return console;
    }

    private ListAppender<ILoggingEvent> listAppender() {
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.setContext(loggerContext);
        appender.start();
        return appender;
    }

    private List<Appender<ILoggingEvent>> rootAppenders() {
        List<Appender<ILoggingEvent>> appenders = new ArrayList<>();
        root.iteratorForAppenders().forEachRemaining(appenders::add);
        return appenders;
    }

    private static LoggingConfigService service(boolean enabled) {
        MaskingLogConfiguration configuration = new MaskingLogConfiguration();
        configuration.setEnabled(enabled);
        configuration.setMaskPatterns(List.of("\\bapi_key[=:]\"?([^\\x2C\\s&\"]+)"));
        LoggingConfigService service = mock(LoggingConfigService.class);
        when(service.getMaskingService()).thenReturn(new MaskingService(configuration, List.of()));
        return service;
    }

    private static List<ILoggingEvent> probeEvents(ListAppender<ILoggingEvent> appender) {
        return appender.list.stream().filter(event -> "probe".equals(event.getLoggerName())).toList();
    }
}
