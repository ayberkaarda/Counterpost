package dev.counterpost.activity;

import dev.counterpost.events.Envelope;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

@Component
@ConditionalOnBooleanProperty("counterpost.events.enabled")
class ActivityListener {

    /** Null unless the event moved money. */
    record Data(ActivityProjection.Transaction transaction) {}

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
            concurrency = "3")
    void on(String value) {
        Envelope<Data> event = json.readValue(value, EVENT);
        if (event.id() == null || event.data() == null) {
            throw new IllegalArgumentException("Not an event: ID or data is missing");
        }
        if (event.data().transaction() != null) {
            projection.apply(event.id(), event.data().transaction());
        }
    }
}
