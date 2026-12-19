package com.icthh.xm.commons.logging.safe;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import lombok.Getter;
import lombok.experimental.Delegate;

public class XmSafeAppenderWrapper implements Appender<ILoggingEvent> {

    private interface Sanitized {
        void doAppend(ILoggingEvent event);
    }

    @Getter
    @Delegate(excludes = Sanitized.class)
    private final Appender<ILoggingEvent> delegate;

    public XmSafeAppenderWrapper(Appender<ILoggingEvent> delegate) {
        this.delegate = delegate;
    }

    // CWE-117: the wrapped appender only sees the event with line breaks replaced in every attacker-reachable text
    @Override
    public void doAppend(ILoggingEvent event) {
        delegate.doAppend(new XmSafeLoggingEvent(event));
    }
}
