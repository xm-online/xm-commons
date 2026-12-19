package com.icthh.xm.commons.logging.safe;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggerContextListener;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.Layout;
import ch.qos.logback.core.OutputStreamAppender;
import ch.qos.logback.core.encoder.Encoder;
import ch.qos.logback.core.encoder.LayoutWrappingEncoder;
import ch.qos.logback.core.net.SyslogAppenderBase;
import ch.qos.logback.core.pattern.DynamicConverter;
import ch.qos.logback.core.pattern.PatternLayoutBase;
import ch.qos.logback.core.pattern.ReplacingCompositeConverter;
import ch.qos.logback.core.pattern.parser.CompositeNode;
import ch.qos.logback.core.pattern.parser.Node;
import ch.qos.logback.core.pattern.parser.Parser;
import ch.qos.logback.core.sift.SiftingAppenderBase;
import ch.qos.logback.core.spi.AppenderAttachable;
import ch.qos.logback.core.spi.ConfigurationEvent;
import ch.qos.logback.core.spi.ConfigurationEvent.EventType;
import ch.qos.logback.core.spi.ConfigurationEventListener;
import ch.qos.logback.core.spi.ContextAwareBase;
import ch.qos.logback.core.spi.ScanException;
import net.logstash.logback.appender.AbstractLogstashTcpSocketAppender;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import static ch.qos.logback.core.spi.ConfigurationEvent.EventType.CONFIGURATION_ENDED_SUCCESSFULLY;
import static ch.qos.logback.core.spi.ConfigurationEvent.EventType.CONFIGURATION_ENDED_WITH_XML_PARSING_ERRORS;
import static ch.qos.logback.core.spi.ConfigurationEvent.EventType.PARTIAL_CONFIGURATION_ENDED_SUCCESSFULLY;
import static com.icthh.xm.commons.logging.pattern.CrlfSanitizer.sanitize;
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
            removeForbiddenAppenders(logger, logger.getName(), notices);
            wrapAppenders(logger, notices);
        }
        notices.forEach(this::logBypassingTurboFilters);
    }

    private void removeForbiddenAppenders(AppenderAttachable<ILoggingEvent> parent, String parentName,
                                          List<Notice> notices) {
        for (Appender<ILoggingEvent> appender : appendersOf(parent)) {
            Appender<ILoggingEvent> target = unwrap(appender);
            Optional<String> reason = forbiddenReason(target);
            if (reason.isPresent()) {
                parent.detachAppender(appender);
                appender.stop();
                String message = format("Removed appender [%s] (%s) of [%s]: %s",
                    target.getName(), target.getClass().getName(), parentName, reason.get());
                addError(message);
                notices.add(new Notice(Level.ERROR, message));
            } else if (target instanceof AppenderAttachable<?> nested) {
                removeForbiddenAppenders(attachableOf(nested), target.getName(), notices);
            }
        }
    }

    private static Optional<String> forbiddenReason(Appender<ILoggingEvent> appender) {
        // CVE-2026-19880: SiftingAppender builds appender names and file paths from MDC values, so a crafted MDC value
        // can traverse the file system; it is removed wherever it is attached and reported as a configuration error
        if (appender instanceof SiftingAppenderBase) {
            return Optional.of("SiftingAppender is not allowed, see CVE-2026-19880");
        }
        // CWE-117: a %replace whose replacement holds a line break puts line breaks back into sanitized event text
        if (patternLayoutOf(appender).filter(XmSafeLoggingGuard::insertsLineBreaks).isPresent()) {
            return Optional.of("%replace that inserts a line break is not allowed, see CWE-117");
        }
        return Optional.empty();
    }

    private static Optional<PatternLayoutBase<?>> patternLayoutOf(Appender<ILoggingEvent> appender) {
        Layout<?> layout = switch (appender) {
            case OutputStreamAppender<?> stream -> layoutOf(stream.getEncoder());
            case AbstractLogstashTcpSocketAppender<?, ?> logstash -> layoutOf(logstash.getEncoder());
            case SyslogAppenderBase<?> syslog -> syslog.getLayout();
            default -> null;
        };
        return layout instanceof PatternLayoutBase<?> patternLayout ? Optional.of(patternLayout) : Optional.empty();
    }

    private static Layout<?> layoutOf(Encoder<?> encoder) {
        return encoder instanceof LayoutWrappingEncoder<?> layoutEncoder ? layoutEncoder.getLayout() : null;
    }

    private static boolean insertsLineBreaks(PatternLayoutBase<?> layout) {
        try {
            return insertsLineBreaks(new Parser<>(layout.getPattern()).parse(), layout.getEffectiveConverterMap());
        } catch (ScanException | RuntimeException e) {
            return false;
        }
    }

    private static boolean insertsLineBreaks(Node node, Map<String, Supplier<DynamicConverter>> converters) {
        for (Node current = node; current != null; current = current.getNext()) {
            if (current instanceof CompositeNode composite && (isLineBreakingReplace(composite, converters)
                || insertsLineBreaks(composite.getChildNode(), converters))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isLineBreakingReplace(CompositeNode node, Map<String, Supplier<DynamicConverter>> converters) {
        Supplier<DynamicConverter> converter = converters.get(String.valueOf(node.getValue()));
        List<String> options = node.getOptions();
        return converter != null && converter.get() instanceof ReplacingCompositeConverter<?>
            && options != null && options.size() > 1 && hasLineBreak(options.get(1));
    }

    private static boolean hasLineBreak(String text) {
        return text != null && !text.equals(sanitize(text));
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
