package com.icthh.xm.commons.logging.safe;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggerContextListener;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.sift.SiftingAppenderBase;
import ch.qos.logback.core.spi.AppenderAttachable;
import ch.qos.logback.core.spi.ConfigurationEvent;
import ch.qos.logback.core.spi.ConfigurationEvent.EventType;
import ch.qos.logback.core.spi.ConfigurationEventListener;
import ch.qos.logback.core.spi.ContextAwareBase;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static ch.qos.logback.core.spi.ConfigurationEvent.EventType.CONFIGURATION_ENDED_SUCCESSFULLY;
import static ch.qos.logback.core.spi.ConfigurationEvent.EventType.CONFIGURATION_ENDED_WITH_XML_PARSING_ERRORS;
import static ch.qos.logback.core.spi.ConfigurationEvent.EventType.PARTIAL_CONFIGURATION_ENDED_SUCCESSFULLY;
import static java.lang.String.format;

public final class XmSafeLoggingGuard extends ContextAwareBase
    implements ConfigurationEventListener, LoggerContextListener {

    private static final String FQCN = XmSafeLoggingGuard.class.getName();
    private static final Set<EventType> CONFIGURATION_ENDED = EnumSet.of(CONFIGURATION_ENDED_SUCCESSFULLY,
        PARTIAL_CONFIGURATION_ENDED_SUCCESSFULLY, CONFIGURATION_ENDED_WITH_XML_PARSING_ERRORS);

    private final LoggerContext loggerContext;

    private XmSafeLoggingGuard(LoggerContext loggerContext) {
        this.loggerContext = loggerContext;
        setContext(loggerContext);
    }

    public static void install(LoggerContext loggerContext) {
        XmSafeLoggingGuard guard = new XmSafeLoggingGuard(loggerContext);
        loggerContext.addConfigurationEventListener(guard);
        loggerContext.addListener(guard);
    }

    @Override
    public void listen(ConfigurationEvent event) {
        if (CONFIGURATION_ENDED.contains(event.getEventType())) {
            secure();
        }
    }

    @Override
    public void onStart(LoggerContext context) {
        secure();
    }

    @Override
    public boolean isResetResistant() {
        return true;
    }

    @Override
    public void onReset(LoggerContext context) {
    }

    @Override
    public void onStop(LoggerContext context) {
    }

    @Override
    public void onLevelChange(Logger logger, Level level) {
    }

    private synchronized void secure() {
        List<Notice> notices = new ArrayList<>();
        for (Logger logger : loggerContext.getLoggerList()) {
            removeSiftingAppenders(logger, logger.getName(), notices);
            wrapAppenders(logger, notices);
        }
        notices.forEach(this::logBypassingTurboFilters);
    }

    // CVE-2026-19880: SiftingAppender builds appender names and file paths from MDC values, so a crafted MDC value
    // can traverse the file system; it is removed wherever it is attached and reported as a configuration error
    private void removeSiftingAppenders(AppenderAttachable<ILoggingEvent> parent, String parentName,
                                        List<Notice> notices) {
        for (Appender<ILoggingEvent> appender : appendersOf(parent)) {
            Appender<ILoggingEvent> target = unwrap(appender);
            if (target instanceof SiftingAppenderBase) {
                parent.detachAppender(appender);
                appender.stop();
                String message = format("Removed appender [%s] (%s) of [%s]: SiftingAppender is not allowed,"
                    + " see CVE-2026-19880", target.getName(), target.getClass().getName(), parentName);
                addError(message);
                notices.add(new Notice(Level.ERROR, message));
            } else if (target instanceof AppenderAttachable<?> nested) {
                removeSiftingAppenders(attachableOf(nested), target.getName(), notices);
            }
        }
    }

    // CWE-117: every appender attached to a logger receives events with line breaks replaced, whatever appenders
    // the logback configuration declares, so a configuration without the sanitizing converters can not forge lines
    private void wrapAppenders(Logger logger, List<Notice> notices) {
        for (Appender<ILoggingEvent> appender : appendersOf(logger)) {
            if (!(appender instanceof XmSafeAppenderWrapper)) {
                logger.detachAppender(appender);
                logger.addAppender(new XmSafeAppenderWrapper(appender));
                notices.add(new Notice(Level.INFO, format("Wrapped appender [%s] (%s) of logger [%s] into %s",
                    appender.getName(), appender.getClass().getName(), logger.getName(),
                    XmSafeAppenderWrapper.class.getSimpleName())));
            }
        }
    }

    private void logBypassingTurboFilters(Notice notice) {
        Logger logger = loggerContext.getLogger(XmSafeLoggingGuard.class);
        if (notice.level().isGreaterOrEqual(logger.getEffectiveLevel())) {
            LoggingEvent event = new LoggingEvent(FQCN, logger, notice.level(), notice.message(), null, null);
            event.setCallerData(new Throwable().getStackTrace());
            logger.callAppenders(event);
        }
    }

    private static Appender<ILoggingEvent> unwrap(Appender<ILoggingEvent> appender) {
        return appender instanceof XmSafeAppenderWrapper wrapper ? wrapper.getDelegate() : appender;
    }

    @SuppressWarnings("unchecked")
    private static AppenderAttachable<ILoggingEvent> attachableOf(AppenderAttachable<?> attachable) {
        return (AppenderAttachable<ILoggingEvent>) attachable;
    }

    private static List<Appender<ILoggingEvent>> appendersOf(AppenderAttachable<ILoggingEvent> parent) {
        List<Appender<ILoggingEvent>> appenders = new ArrayList<>();
        parent.iteratorForAppenders().forEachRemaining(appenders::add);
        return appenders;
    }

    private record Notice(Level level, String message) {
    }
}
