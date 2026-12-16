package com.icthh.xm.commons.logging.aop;

import ch.qos.logback.classic.spi.IThrowableProxy;
import com.icthh.xm.commons.logging.util.MaskingService;
import lombok.experimental.Delegate;

import java.util.Arrays;

/**
 * Log view of an exception with credentials masked in the message of the exception, of its causes and of its
 * suppressed exceptions. Class names and stack frames are unchanged; the original exception is not modified.
 * The masking service is resolved on the logging caller thread, so the tenant rules also apply when the logback
 * worker thread renders the stack trace.
 */
public class MaskingThrowableProxy implements IThrowableProxy {

    private interface Masked {
        String getOverridingMessage();

        String getMessage();

        IThrowableProxy getCause();

        IThrowableProxy[] getSuppressed();
    }

    @Delegate(excludes = Masked.class)
    private final IThrowableProxy delegate;
    private final MaskingService maskingService;

    public MaskingThrowableProxy(IThrowableProxy delegate, MaskingService maskingService) {
        this.delegate = delegate;
        this.maskingService = maskingService;
    }

    public static IThrowableProxy wrap(IThrowableProxy throwableProxy, MaskingService maskingService) {
        return throwableProxy == null ? null : new MaskingThrowableProxy(throwableProxy, maskingService);
    }

    @Override
    public String getOverridingMessage() {
        return mask(delegate.getOverridingMessage());
    }

    @Override
    public String getMessage() {
        return mask(delegate.getMessage());
    }

    @Override
    public IThrowableProxy getCause() {
        return wrap(delegate.getCause(), maskingService);
    }

    @Override
    public IThrowableProxy[] getSuppressed() {
        IThrowableProxy[] suppressed = delegate.getSuppressed();
        if (suppressed == null) {
            return null;
        }
        return Arrays.stream(suppressed)
            .map(throwableProxy -> wrap(throwableProxy, maskingService))
            .toArray(IThrowableProxy[]::new);
    }

    private String mask(String message) {
        return message == null ? null : maskingService.maskMessage(message);
    }
}
