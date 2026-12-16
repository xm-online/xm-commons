package com.icthh.xm.commons.logging.util;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.joran.spi.JoranException;
import ch.qos.logback.core.read.ListAppender;
import com.icthh.xm.commons.logging.config.LoggingConfig.MaskingLogConfiguration;
import com.icthh.xm.commons.logging.config.LoggingConfigService;
import com.icthh.xm.commons.logging.config.LoggingConfigServiceStub;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MaskingAsyncAppenderUnitTest {

    private static final String CONFIG = """
        <configuration>
            <appender name="LIST" class="ch.qos.logback.core.read.ListAppender"/>
            <appender name="STDOUT_JSON" class="com.icthh.xm.commons.logging.util.MaskingAsyncAppender">
                <queueSize>512</queueSize>
                <appender-ref ref="LIST"/>
            </appender>
            <root level="INFO">
                <appender-ref ref="STDOUT_JSON"/>
            </root>
        </configuration>
        """;

    private LoggerContext loggerContext;
    private Logger logger;
    private ListAppender<ILoggingEvent> child;
    private LoggingConfigService loggingConfigService;
    private MaskingAsyncAppender appender;

    @BeforeEach
    void setUp() {
        loggerContext = new LoggerContext();
        loggerContext.setMDCAdapter(new LogbackMDCAdapter());
        logger = loggerContext.getLogger("probe");
        child = new ListAppender<>();
        child.setContext(loggerContext);
        child.start();
        loggingConfigService = mock(LoggingConfigService.class);
        when(loggingConfigService.getMaskingService()).thenReturn(maskingService());
        appender = new MaskingAsyncAppender();
        appender.setLoggingConfigService(loggingConfigService);
        appender.setName("STDOUT_JSON");
        appender.setContext(loggerContext);
        appender.addAppender(child);
    }

    @Test
    void isConfiguredFromLogbackConfiguration() throws JoranException {
        JoranConfigurator configurator = new JoranConfigurator();
        configurator.setContext(loggerContext);
        configurator.doConfigure(new ByteArrayInputStream(CONFIG.getBytes(StandardCharsets.UTF_8)));

        Appender<ILoggingEvent> configured = loggerContext.getLogger(Logger.ROOT_LOGGER_NAME).getAppender("STDOUT_JSON");
        assertThat(configured).isExactlyInstanceOf(MaskingAsyncAppender.class);
        MaskingAsyncAppender maskingAppender = (MaskingAsyncAppender) configured;
        assertThat(maskingAppender.isStarted()).isTrue();
        assertThat(maskingAppender.getQueueSize()).isEqualTo(512);
        ListAppender<ILoggingEvent> list = (ListAppender<ILoggingEvent>) maskingAppender.getAppender("LIST");

        loggerContext.getLogger("probe").info("before service api_key=K0-PLAIN");
        maskingAppender.setLoggingConfigService(loggingConfigService);
        loggerContext.getLogger("probe").info("after service api_key=K1-SECRET");
        maskingAppender.stop();

        assertThat(list.list).extracting(ILoggingEvent::getFormattedMessage)
            .containsExactly("before service api_key=K0-PLAIN", "after service api_key=*********");
    }

    @Test
    void logsEventAsIsWhenMaskingServiceIsNull() {
        appender.setLoggingConfigService(new LoggingConfigServiceStub());
        ILoggingEvent event = event(null, new RuntimeException("outer api_key=K-SECRET"));

        assertThat(appender.mask(event)).isSameAs(event);
        assertThat(loggerContext.getStatusManager().getCopyOfStatusList())
            .anySatisfy(status -> assertThat(status.getMessage()).isEqualTo("Log masking failed, event logged as is"));
    }

    @Test
    void passesEventUnchangedWithoutLoggingConfigService() {
        appender.setLoggingConfigService(null);
        ILoggingEvent event = event("call api_key=K-SECRET", null);

        assertThat(appender.mask(event)).isSameAs(event);
        assertThat(loggerContext.getStatusManager().getCopyOfStatusList())
            .noneSatisfy(status -> assertThat(status.getMessage()).isEqualTo("Log masking failed, event logged as is"));
    }

    @Test
    void passesEventUnchangedWhenNothingMasked() {
        ILoggingEvent event = event("call barcode=BC-1, token=TARIFF-1", null);

        assertThat(appender.mask(event)).isSameAs(event);
    }

    @Test
    void masksFormattedMessage() {
        LoggingEvent event = new LoggingEvent(getClass().getName(), logger, Level.WARN,
            "rdDto={}", null, new Object[] {"ReturnDispatchDto(barcode=BC-1, senderBearer=SB-1, senderToken=ST-22)"});
        event.setMDCPropertyMap(Map.of("rid", "RID-1"));

        ILoggingEvent masked = appender.mask(event);

        assertThat(masked).isNotSameAs(event);
        assertThat(masked.getFormattedMessage())
            .isEqualTo("rdDto=ReturnDispatchDto(barcode=BC-1, senderBearer=****, senderToken=*****)");
        assertThat(masked.getMessage()).isEqualTo(masked.getFormattedMessage());
        assertThat(masked.getArgumentArray()).isEmpty();
        assertThat(masked.getLevel()).isEqualTo(Level.WARN);
        assertThat(masked.getLoggerName()).isEqualTo("probe");
        assertThat(masked.getThreadName()).isEqualTo(event.getThreadName());
        assertThat(masked.getMDCPropertyMap()).containsEntry("rid", "RID-1");
        assertThat(masked.getInstant()).isEqualTo(event.getInstant());
        assertThat(masked.getTimeStamp()).isEqualTo(event.getTimeStamp());
        assertThat(masked.getThrowableProxy()).isNull();
    }

    @Test
    void masksThrowableChain() {
        IllegalStateException cause = new IllegalStateException("inner Authorization=Bearer B-SECRET");
        RuntimeException error = new RuntimeException("outer api_key=K-SECRET", cause);
        error.addSuppressed(new IllegalArgumentException("closing partnerToken=P-SECRET"));
        LoggingEvent event = new LoggingEvent(getClass().getName(), logger, Level.ERROR, "failed {}", error,
            new Object[] {"barcode=BC-1"});

        ILoggingEvent masked = appender.mask(event);

        IThrowableProxy proxy = masked.getThrowableProxy();
        assertThat(masked.getFormattedMessage()).isEqualTo("failed barcode=BC-1");
        assertThat(masked.getMessage()).isEqualTo("failed barcode=BC-1");
        assertThat(masked.getArgumentArray()).isEmpty();
        assertThat(proxy.getClassName()).isEqualTo(RuntimeException.class.getName());
        assertThat(proxy.getMessage()).isEqualTo("outer api_key=********");
        assertThat(proxy.getStackTraceElementProxyArray())
            .isEqualTo(event.getThrowableProxy().getStackTraceElementProxyArray());
        assertThat(proxy.getCause().getClassName()).isEqualTo(IllegalStateException.class.getName());
        assertThat(proxy.getCause().getMessage()).isEqualTo("inner Authorization=Bearer ********");
        assertThat(proxy.getSuppressed()).hasSize(1);
        assertThat(proxy.getSuppressed()[0].getMessage()).isEqualTo("closing partnerToken=********");
        assertThat(error.getMessage()).isEqualTo("outer api_key=K-SECRET");
        assertThat(cause.getMessage()).isEqualTo("inner Authorization=Bearer B-SECRET");
    }

    @Test
    void resolvesMaskingServiceOnceOnCallerThread() {
        RuntimeException error = new RuntimeException("outer api_key=K-SECRET",
            new IllegalStateException("inner api_key=K2-SECRET"));
        ILoggingEvent masked = appender.mask(event("message api_key=K3-SECRET", error));

        assertThat(masked.getThrowableProxy().getMessage()).isEqualTo("outer api_key=********");
        assertThat(masked.getThrowableProxy().getCause().getMessage()).isEqualTo("inner api_key=*********");
        verify(loggingConfigService, times(1)).getMaskingService();
    }

    @Test
    void logsEventAsIsWhenMaskingFails() {
        LoggingConfigService failing = mock(LoggingConfigService.class);
        when(failing.getMaskingService()).thenThrow(new IllegalStateException("broken"));
        appender.setLoggingConfigService(failing);
        ILoggingEvent event = event("call api_key=K-SECRET", null);

        assertThat(appender.mask(event)).isSameAs(event);
        assertThat(loggerContext.getStatusManager().getCopyOfStatusList())
            .anySatisfy(status -> assertThat(status.getMessage()).isEqualTo("Log masking failed, event logged as is"));
    }

    @Test
    void queuesMaskedEventForChild() {
        appender.start();

        appender.doAppend(event("call api_key=K-SECRET", null));
        appender.stop();

        List<ILoggingEvent> events = child.list;
        assertThat(events).hasSize(1);
        assertThat(events.getFirst().getFormattedMessage()).isEqualTo("call api_key=********");
    }

    @Test
    void skipsMaskingOfDiscardedEvent() {
        appender.setDiscardingThreshold(appender.getQueueSize() + 1);
        appender.start();

        appender.doAppend(event("discarded api_key=K-SECRET", null));
        verify(loggingConfigService, never()).getMaskingService();
        appender.doAppend(new LoggingEvent(getClass().getName(), logger, Level.WARN, "kept api_key=K-SECRET", null, null));
        appender.stop();

        assertThat(child.list).extracting(ILoggingEvent::getFormattedMessage).containsExactly("kept api_key=********");
    }

    private LoggingEvent event(String message, Throwable throwable) {
        return new LoggingEvent(getClass().getName(), logger, Level.INFO, message, throwable, null);
    }

    static MaskingService maskingService() {
        MaskingLogConfiguration configuration = new MaskingLogConfiguration();
        configuration.setEnabled(true);
        configuration.setMaskPatterns(List.of(
            "\\b(?:senderToken|senderBearer|partnerToken|registrationToken|authToken)=([^\\x2C\\s)&\"]+)",
            "\\bapi_key[=:]\"?([^\\x2C\\s&\"]+)",
            "\\bAuthorization[=:]\"?(?:Bearer |Basic )?([^\\x2C\\s\"]+)"));
        return new MaskingService(configuration, List.of());
    }
}
