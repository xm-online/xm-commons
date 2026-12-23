package com.icthh.xm.commons.messaging.event.system;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Collection;

/**
 * Data of the EVICT_LOCAL_CACHES event. A null or empty list means all.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class EvictLocalCachesData {

    private Collection<String> services;
    private Collection<String> caches;

}
