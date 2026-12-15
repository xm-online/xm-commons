package com.icthh.xm.commons.logging.aop;

import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import com.icthh.xm.commons.logging.config.LoggingConfig.MaskingLogConfiguration;
import com.icthh.xm.commons.logging.util.MaskingService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MaskingThrowableProxyUnitTest {

    @Test
    void cyclicCauseDelegatesIsCyclic() {
        RuntimeException first = new RuntimeException("first api_key=K1-SECRET");
        IllegalStateException second = new IllegalStateException("second api_key=K2-SECRET");
        first.initCause(second);
        second.initCause(first);

        IThrowableProxy proxy = MaskingThrowableProxy.wrap(new ThrowableProxy(first),
            maskingService());
        String rendered = ThrowableProxyUtil.asString(proxy);

        assertThat(rendered).contains("first api_key=*********", "second api_key=*********").doesNotContain("SECRET");
        IThrowableProxy circular = proxy.getCause().getCause();
        assertThat(circular.isCyclic()).isTrue();
        assertThat(circular.getCause()).isNull();
    }

    @Test
    void nullMessageStaysNull() {
        ThrowableProxy delegate = new ThrowableProxy(new RuntimeException());
        IThrowableProxy proxy = MaskingThrowableProxy.wrap(delegate, maskingService());

        assertThat(proxy.getMessage()).isNull();
        assertThat(proxy.getOverridingMessage()).isEqualTo(delegate.getOverridingMessage());
        assertThat(proxy.getSuppressed()).isEmpty();
    }

    @Test
    void wrapOfNullIsNull() {
        assertThat(MaskingThrowableProxy.wrap(null, maskingService())).isNull();
    }

    private static MaskingService maskingService() {
        MaskingLogConfiguration configuration = new MaskingLogConfiguration();
        configuration.setEnabled(true);
        configuration.setMaskPatterns(List.of("\\bapi_key[=:]\"?([^\\x2C\\s&\"]+)"));
        return new MaskingService(configuration, List.of());
    }
}
