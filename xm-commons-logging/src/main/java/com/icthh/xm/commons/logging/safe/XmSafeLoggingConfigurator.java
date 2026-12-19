package com.icthh.xm.commons.logging.safe;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.Configurator;
import ch.qos.logback.classic.spi.ConfiguratorRank;
import ch.qos.logback.core.spi.ContextAwareBase;

import static ch.qos.logback.classic.spi.ConfiguratorRank.CUSTOM_TOP_PRIORITY;

@ConfiguratorRank(CUSTOM_TOP_PRIORITY)
public class XmSafeLoggingConfigurator extends ContextAwareBase implements Configurator {

    @Override
    public ExecutionStatus configure(LoggerContext context) {
        XmSafeLoggingGuard.install(context);
        return ExecutionStatus.INVOKE_NEXT_IF_ANY;
    }
}
