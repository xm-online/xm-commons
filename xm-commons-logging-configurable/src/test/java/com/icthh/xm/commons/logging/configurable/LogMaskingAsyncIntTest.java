package com.icthh.xm.commons.logging.configurable;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.read.ListAppender;
import com.icthh.xm.commons.logging.util.MaskingAsyncAppender;
import com.icthh.xm.commons.security.spring.config.XmAuthenticationContextConfiguration;
import com.icthh.xm.commons.tenant.TenantContextHolder;
import com.icthh.xm.commons.tenant.TenantContextUtils;
import com.icthh.xm.commons.tenant.spring.config.TenantContextConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tenant rules mask the events of a masking asynchronous ROOT appender: masking runs on the logging caller thread, the
 * worker thread of the asynchronous appender renders the masked event.
 */
@ExtendWith(SpringExtension.class)
@SpringBootTest(classes = {
    TenantContextConfiguration.class,
    LoggingRefreshableConfiguration.class,
    XmAuthenticationContextConfiguration.class
}, properties = {"spring.application.name=testApp"})
public class LogMaskingAsyncIntTest {

    private static final String UPDATE_KEY = "/config/tenants/TESTASYNC/testApp/logging.yml";

    @Autowired
    private TenantContextHolder tenantContextHolder;
    @Autowired
    private LoggingRefreshableConfiguration loggingRefreshableConfiguration;

    private LoggerContext loggerContext;
    private MaskingAsyncAppender asyncAppender;
    private ListAppender<ILoggingEvent> child;
    private Logger root;
    private final List<Appender<ILoggingEvent>> savedAppenders = new ArrayList<>();

    @BeforeEach
    void setUp() {
        loggingRefreshableConfiguration.onRefresh(UPDATE_KEY,
            "masking:\n  enabled: true\n  maskPatterns:\n    - \"token=([^,\\\\s]+)\"\n");
        loggerContext = (LoggerContext) LoggerFactory.getILoggerFactory();
        root = loggerContext.getLogger(Logger.ROOT_LOGGER_NAME);
        root.iteratorForAppenders().forEachRemaining(savedAppenders::add);
        savedAppenders.forEach(root::detachAppender);
        child = new ListAppender<>();
        child.setContext(loggerContext);
        child.start();
        asyncAppender = new MaskingAsyncAppender();
        asyncAppender.setName("STDOUT");
        asyncAppender.setContext(loggerContext);
        asyncAppender.addAppender(child);
        asyncAppender.start();
        root.addAppender(asyncAppender);
        new LogMaskingConfiguration(loggingRefreshableConfiguration);
    }

    @AfterEach
    void tearDown() {
        tenantContextHolder.getPrivilegedContext().destroyCurrentContext();
        List<Appender<ILoggingEvent>> appenders = new ArrayList<>();
        root.iteratorForAppenders().forEachRemaining(appenders::add);
        appenders.forEach(appender -> {
            root.detachAppender(appender);
            appender.stop();
        });
        savedAppenders.forEach(root::addAppender);
    }

    @Test
    void tenantRulesMaskOnlyInTenantContext() {
        Logger logger = loggerContext.getLogger("probe");
        logger.info("no tenant token=T1-SECRET, attribute=a");
        TenantContextUtils.setTenant(tenantContextHolder, "TESTASYNC");
        logger.info("tenant token=T2-SECRET, attribute=b");
        asyncAppender.stop();

        assertThat(probeEvents(child)).extracting(ILoggingEvent::getFormattedMessage).containsExactly(
            "no tenant token=T1-SECRET, attribute=a",
            "tenant token=*********, attribute=b");
    }

    @Test
    void tenantRulesMaskExceptionMessagesRenderedByWorkerThread() {
        TenantContextUtils.setTenant(tenantContextHolder, "TESTASYNC");
        loggerContext.getLogger("probe").error("call failed",
            new IllegalStateException("outer token=T3-SECRET", new IllegalArgumentException("inner token=T4-SECRET")));
        asyncAppender.stop();

        assertThat(probeEvents(child)).hasSize(1);
        assertThat(ThrowableProxyUtil.asString(probeEvents(child).getFirst().getThrowableProxy()))
            .contains("outer token=*********", "inner token=*********")
            .doesNotContain("SECRET");
    }

    private static List<ILoggingEvent> probeEvents(ListAppender<ILoggingEvent> appender) {
        return appender.list.stream().filter(event -> "probe".equals(event.getLoggerName())).toList();
    }
}
