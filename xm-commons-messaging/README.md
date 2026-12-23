# xm-commons-messaging

## System topic events

A service listens to the Kafka topic `application.kafka-system-topic` (default `system_topic`) when it has at least one
`SystemTopicEventHandler` bean and `application.kafka-enabled` is not `false`.
The optional `application.kafka-metadata-max-age` (milliseconds) sets `metadata.max.age.ms` of the consumer.

To process a new event type, add a handler bean. The listener does not change:

```java
@Component
public class MyEventHandler implements SystemTopicEventHandler {

    @Override
    public boolean supports(String eventType) {
        return "MY_EVENT".equals(eventType);
    }

    @Override
    public void execute(SystemEvent event) {
        // runs in the context of the event tenant
    }
}
```

- Every replica has its own consumer group, so the handler runs on each replica. Do not use it for actions that must run
  once, for example a database update.
- A replica gets only events published after its consumer is assigned to the topic. It can miss an event published
  during its start.
- An event without `tenantKey` is handled without a tenant context.
- An empty or unreadable message is logged and skipped.
- A failed handler is logged. It does not stop the other handlers, and the event is not retried.
