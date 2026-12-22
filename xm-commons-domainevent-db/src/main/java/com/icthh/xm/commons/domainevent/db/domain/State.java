package com.icthh.xm.commons.domainevent.db.domain;

public record State(Object previous, Object current) {

    public boolean isNull() {
        return previous == null && current == null;
    }
}
