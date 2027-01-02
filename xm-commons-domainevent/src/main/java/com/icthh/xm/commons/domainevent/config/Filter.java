package com.icthh.xm.commons.domainevent.config;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import lombok.Getter;
import lombok.Setter;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Getter
@Setter
public class Filter {

    private String key;
    @JsonSetter(nulls = Nulls.SKIP, contentNulls = Nulls.SKIP)
    private Map<String, List<EntityFilter>> dsl = new HashMap<>();
}
