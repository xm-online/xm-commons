package com.icthh.xm.commons.logging.util;

import ch.qos.logback.classic.AsyncAppender;
import ch.qos.logback.classic.spi.ILoggingEvent;
import com.icthh.xm.commons.logging.aop.MaskedLoggingEvent;
import com.icthh.xm.commons.logging.aop.MaskingThrowableProxy;
import com.icthh.xm.commons.logging.config.LoggingConfigService;
import lombok.Setter;

import java.util.Objects;

/**
 * Asynchronous appender that masks credentials in the formatted message and exception messages on the logging caller
 * thread, where the tenant context is available, before the event is queued. Declare it in the logback configuration
 * in place of {@link AsyncAppender}; the masking configuration sets the {@link LoggingConfigService}, and events
 * appended before that are queued as is.
 */
public class MaskingAsyncAppender extends AsyncAppender {

    @Setter
    private volatile LoggingConfigService loggingConfigService;

    @Override
    protected void append(ILoggingEvent event) {
        if (isQueueBelowDiscardingThreshold() && isDiscardable(event)) {
            return;
        }
        super.append(mask(event));
    }

    ILoggingEvent mask(ILoggingEvent event) {
        LoggingConfigService configService = loggingConfigService;
        if (configService == null) {
            return event;
        }

        try {
            MaskingService maskingService = Objects.requireNonNull(configService.getMaskingService(),
                "masking service is null");
            String message = event.getFormattedMessage();
            String maskedMessage = message == null ? null : maskingService.maskMessage(message);
            if (Objects.equals(message, maskedMessage) && event.getThrowableProxy() == null) {
                return event;
            }
            return new MaskedLoggingEvent(event, maskedMessage == null ? event.getMessage() : maskedMessage,
                MaskingThrowableProxy.wrap(event.getThrowableProxy(), maskingService));
        } catch (RuntimeException e) {
            addError("Log masking failed, event logged as is", e);
            return event;
        }
    }
}
