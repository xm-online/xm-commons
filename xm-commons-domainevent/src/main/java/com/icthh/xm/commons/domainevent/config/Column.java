package com.icthh.xm.commons.domainevent.config;

import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

@Getter
@Setter
@EqualsAndHashCode
@ToString
public class Column {

    private List<String> in;
    private List<String> notIn;
    private String equals;
    private String notEquals;
    private String match;

    public boolean match(String value) {

        String text = value == null ? "null" : value;

        if (Objects.nonNull(in)) {
            return in.contains(text);
        }
        if (Objects.nonNull(notIn)) {
            return !notIn.contains(text);
        }
        if (Objects.nonNull(equals)) {
            return equals.equals(text);
        }
        if (Objects.nonNull(notEquals)) {
            return !notEquals.equals(text);
        }
        if (Objects.nonNull(match)) {
            return value != null && Pattern.matches(match, value);
        }

        return false;
    }

}
