## xm-commons-cache
XM^online commons project for cache implementation.

This functionality allows to use Caffeine cache in lep environment.

Cache configuration for tenant is stored in cache.yml
```yaml
---
- cacheName: "CacheName1"
  strategy: "CAFFEINE"   # optional, default CAFFEINE
  initialCapacity: 10
  maximumSize: 100
  expireAfterWrite: 60
  expireAfterAccess: 60
  recordStats: true
```
Settings works same as Caffeine Cache Settings.

### Strategies

Each cache entry may declare a `strategy`. The default is `CAFFEINE`. New
strategies are pluggable: any Spring bean implementing `StrategyCacheManager`
is auto-discovered by `DynamicTenantCacheManager`, which routes per-cache
requests to the matching strategy implementation.

Additional strategies are shipped as separate modules — for example the
`REDIS` strategy lives in [`xm-commons-cache-redis`](../xm-commons-cache-redis).
Add that module to your application to enable Redis-backed caches; this core
module has no dependency on Spring Data Redis.

Once created cache could not be destroyed in runtime after create. Cache will be purged but not destroyed.
```cache.yml``` update will trigger purge of all tenant caches 

### Evict in-memory caches on all replicas

When `application.tenant-cache.enabled` or `application.tenant-memory-cache.enabled` is `true`, and
`application.kafka-enabled` is not `false`, the service handles the `EVICT_LOCAL_CACHES` event of the
[system topic](../xm-commons-messaging/README.md). One event evicts the `CAFFEINE` caches of the tenant on all replicas:

```json
{
  "eventId": "a1b2c3",
  "messageSource": "manual",
  "eventType": "EVICT_LOCAL_CACHES",
  "tenantKey": "TENANT1",
  "startDate": "2026-12-23T10:00:00Z",
  "data": { "services": ["entity", "gate"], "caches": ["cacheA"] }
}
```

- `tenantKey` is required. Caches of other strategies, for example `REDIS`, are not evicted.
- `data.services` lists target services by `spring.application.name`. Without the list, or with an empty one, every
  listening service evicts.
- `data.caches` lists cache names from `cache.yml`. Without the list, or with an empty one, all `CAFFEINE` caches of the
  tenant are evicted.
- An event where `data` is not an object, or `services` or `caches` is not a list, is ignored.
- A cache that cannot be evicted is logged and does not stop the others.

To send the event, call `SystemTopicEventProducer.sendEvent(SystemEventType.EVICT_LOCAL_CACHES, tenantKey, new EvictLocalCachesData(services, caches))`
from `xm-commons-messaging`.
The sending service does not need this module.

This module brings `xm-commons-messaging` and `xm-commons-topic` transitively. Both contain Spring components that
become active in a service that scans `com.icthh.xm`.
