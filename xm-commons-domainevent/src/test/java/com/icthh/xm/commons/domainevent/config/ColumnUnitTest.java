package com.icthh.xm.commons.domainevent.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ColumnUnitTest {

    @Test
    public void equalsNullMatchesNullValue() {
        Column column = new Column();
        column.setEquals("null");

        assertTrue(column.match(null));
        assertFalse(column.match("PAID"));
    }

    @Test
    public void regexDoesNotMatchNullValue() {
        Column column = new Column();
        column.setMatch("(.|\\s)*\\S(.|\\s)*");

        assertFalse(column.match(null));
        assertTrue(column.match("PAID"));
    }
}
