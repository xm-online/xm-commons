package com.icthh.xm.commons.domainevent.config;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import lombok.Getter;
import lombok.Setter;

import java.util.HashMap;
import java.util.Map;

@Getter
@Setter
public class EventPublisherConfig {
    private boolean enabled;
    @JsonSetter(nulls = Nulls.SKIP, contentNulls = Nulls.SKIP)
    private Map<String, SourceConfig> sources = new HashMap<>();
    private PublisherConfig publisher;
}
