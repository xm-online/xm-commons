package com.icthh.xm.commons.logging.safe;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import lombok.experimental.Delegate;
import org.slf4j.event.KeyValuePair;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.icthh.xm.commons.logging.pattern.CrlfSanitizer.sanitize;

final class XmSafeLoggingEvent implements ILoggingEvent {

    private static final Set<Class<?>> IMMUTABLE_KEY_VALUE_TYPES = Set.of(Boolean.class, Byte.class, Short.class,
        Integer.class, Long.class, Float.class, Double.class, BigInteger.class, BigDecimal.class);

    private interface Sanitized {
        String getThreadName();

        String getLoggerName();

        String getMessage();

        Object[] getArgumentArray();

        String getFormattedMessage();

        IThrowableProxy getThrowableProxy();

        Map<String, String> getMDCPropertyMap();

        Map<String, String> getMdc();

        List<KeyValuePair> getKeyValuePairs();
    }

    @Delegate(excludes = Sanitized.class)
    private final ILoggingEvent delegate;

    XmSafeLoggingEvent(ILoggingEvent delegate) {
        this.delegate = delegate;
    }

    @Override
    public String getThreadName() {
        return sanitize(delegate.getThreadName());
    }

    @Override
    public String getLoggerName() {
        return sanitize(delegate.getLoggerName());
    }

    @Override
    public String getMessage() {
        return sanitize(delegate.getMessage());
    }

    @Override
    public Object[] getArgumentArray() {
        Object[] arguments = delegate.getArgumentArray();
        return arguments == null ? null : Arrays.stream(arguments).map(XmSafeLoggingEvent::sanitizeValue).toArray();
    }

    @Override
    public String getFormattedMessage() {
        return sanitize(delegate.getFormattedMessage());
    }

    @Override
    public IThrowableProxy getThrowableProxy() {
        return XmSafeThrowableProxy.wrap(delegate.getThrowableProxy());
    }

    @Override
    public Map<String, String> getMDCPropertyMap() {
        return sanitizeMap(delegate.getMDCPropertyMap());
    }

    @Override
    @Deprecated
    public Map<String, String> getMdc() {
        return getMDCPropertyMap();
    }

    @Override
    public List<KeyValuePair> getKeyValuePairs() {
        List<KeyValuePair> pairs = delegate.getKeyValuePairs();
        return pairs == null ? null : pairs.stream()
            .map(pair -> new KeyValuePair(sanitize(pair.key), sanitizeKeyValue(pair.value)))
            .toList();
    }

    private static Object sanitizeValue(Object value) {
        return value instanceof String text ? sanitize(text) : value;
    }

    private static Object sanitizeKeyValue(Object value) {
        if (value == null || IMMUTABLE_KEY_VALUE_TYPES.contains(value.getClass())) {
            return value;
        }
        return sanitize(String.valueOf(value));
    }

    private static Map<String, String> sanitizeMap(Map<String, String> map) {
        if (map == null || map.entrySet().stream().noneMatch(XmSafeLoggingEvent::hasLineBreak)) {
            return map;
        }
        Map<String, String> sanitized = new LinkedHashMap<>();
        map.forEach((key, value) -> sanitized.put(sanitize(key), sanitize(value)));
        return sanitized;
    }

    private static boolean hasLineBreak(Map.Entry<String, String> entry) {
        return hasLineBreak(entry.getKey()) || hasLineBreak(entry.getValue());
    }

    private static boolean hasLineBreak(String text) {
        return text != null && !text.equals(sanitize(text));
    }
}
