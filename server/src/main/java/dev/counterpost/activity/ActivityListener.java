package dev.counterpost.activity;

import dev.counterpost.events.Envelope;
import dev.counterpost.events.EventType;
import dev.counterpost.web.Ids;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

@Component
@ConditionalOnBooleanProperty("counterpost.events.enabled")
class ActivityListener {

    record Data(ActivityProjection.Transaction transaction) {}

    private static final Set<String> MOVEMENTS = Stream.of(
                    EventType.MONEY_DEPOSITED,
                    EventType.MONEY_WITHDRAWN,
                    EventType.MONEY_TRANSFERRED,
                    EventType.TRANSACTION_REVERSED,
                    EventType.PAYMENT_CAPTURED,
                    EventType.PAYMENT_REFUNDED)
            .map(EventType::wireName)
            .collect(Collectors.toUnmodifiableSet());

    private static final TypeReference<Envelope<Data>> EVENT = new TypeReference<>() {};

    private final ActivityProjection projection;
    private final JsonMapper json;

    ActivityListener(ActivityProjection projection, JsonMapper json) {
        this.projection = projection;
        // New fields in an event must not break its readers.
        this.json = json.rebuild()
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
    }

    /** The offset is committed after the database transaction. A crash in between repeats the event. */
    @KafkaListener(
            id = "counterpost-" + ActivityProjection.CONSUMER,
            topics = "${counterpost.events.topic}",
            concurrency = "3",
            // Started by the publisher as soon as Kafka is there.
            autoStartup = "false")
    void on(String value) {
        Envelope<Data> event = json.readValue(value, EVENT);
        if (event.id() == null || !event.id().matches(Ids.EVENT) || event.type() == null) {
            throw new IllegalArgumentException("Not an event: ID or type is missing");
        }
        // Types that this consumer does not know may mention a transaction without being about it.
        if (!MOVEMENTS.contains(event.type())) {
            return;
        }
        if (event.data() == null
                || event.data().transaction() == null
                || event.data().transaction().entries() == null) {
            throw new IllegalArgumentException(event.type() + " without entries");
        }
        projection.apply(event.id(), event.data().transaction());
    }
}
