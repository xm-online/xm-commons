package com.icthh.xm.commons.logging.safe;

import ch.qos.logback.classic.spi.IThrowableProxy;
import lombok.experimental.Delegate;

import java.util.Arrays;

import static com.icthh.xm.commons.logging.pattern.CrlfSanitizer.sanitize;

final class XmSafeThrowableProxy implements IThrowableProxy {

    private interface Sanitized {
        String getOverridingMessage();

        String getMessage();

        IThrowableProxy getCause();

        IThrowableProxy[] getSuppressed();
    }

    @Delegate(excludes = Sanitized.class)
    private final IThrowableProxy delegate;

    private XmSafeThrowableProxy(IThrowableProxy delegate) {
        this.delegate = delegate;
    }

    static IThrowableProxy wrap(IThrowableProxy throwableProxy) {
        return throwableProxy == null ? null : new XmSafeThrowableProxy(throwableProxy);
    }

    @Override
    public String getOverridingMessage() {
        return sanitize(delegate.getOverridingMessage());
    }

    @Override
    public String getMessage() {
        return sanitize(delegate.getMessage());
    }

    @Override
    public IThrowableProxy getCause() {
        return wrap(delegate.getCause());
    }

    @Override
    public IThrowableProxy[] getSuppressed() {
        IThrowableProxy[] suppressed = delegate.getSuppressed();
        return suppressed == null ? null : Arrays.stream(suppressed)
            .map(XmSafeThrowableProxy::wrap)
            .toArray(IThrowableProxy[]::new);
    }
}
