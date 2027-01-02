package com.icthh.xm.commons.domainevent.config;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Set;

@Data
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class WebSourceConfig extends SourceConfig {

    @JsonSetter(nulls = Nulls.AS_EMPTY)
    private List<TransformMappingConfig> transform = List.of();
    @JsonSetter(nulls = Nulls.AS_EMPTY)
    private List<FilterConfig> filter = List.of();
    @JsonSetter(nulls = Nulls.AS_EMPTY)
    private Set<String> headers = Set.of("cookie", "authorization");
}
