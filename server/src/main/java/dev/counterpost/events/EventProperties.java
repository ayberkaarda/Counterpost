package dev.counterpost.events;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param enabled off for tests that do not need events; they then wait in the outbox
 * @param publishInterval how often the outbox is checked when it was empty
 * @param retention how long published events and the memory of consumers are kept
 */
@ConfigurationProperties("counterpost.events")
record EventProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("counterpost.events") String topic,
        @DefaultValue("200ms") Duration publishInterval,
        @DefaultValue("30d") Duration retention) {}
