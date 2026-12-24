package com.icthh.xm.commons.messaging.event.system.topic;

import com.icthh.xm.commons.messaging.event.system.SystemEvent;

/**
 * Handler of system topic events. To process a new event type, declare a bean of this type.
 *
 * <p>Every replica has its own consumer group, so the handler runs on each replica. Use it for the state of the
 * replica itself, for example in-memory caches, and not for actions that must run once, for example a database update.
 */
public abstract class SystemTopicAbstractHandler {

    public abstract boolean supports(String eventType);

    /**
     * Process the event. It runs in the context of the event tenant, or without a tenant if the event has no tenant key.
     *
     * @param event the system topic event
     */
    public abstract void execute(SystemEvent event);

}
