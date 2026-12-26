package dev.counterpost.events;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.support.SendResult;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Moves events from the outbox to Kafka, at least once and in order per key.
 *
 * <p>One batch is one Kafka transaction inside one database transaction. If anything fails before the events are marked,
 * the whole batch is sent again. Consumers read only committed records, so a failed batch cannot reach them in part and
 * out of order.
 */
@Component
@ConditionalOnBooleanProperty("counterpost.events.enabled")
class OutboxPublisher {

    static final int BATCH = 500;

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final Outbox outbox;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate transaction;
    private final EventProperties properties;
    private final KafkaAdmin admin;
    private final KafkaListenerEndpointRegistry listeners;
    private boolean connected;

    OutboxPublisher(
            Outbox outbox,
            @Qualifier(KafkaConfiguration.OUTBOX_TEMPLATE) KafkaTemplate<String, String> kafka,
            TransactionTemplate transaction,
            EventProperties properties,
            KafkaAdmin admin,
            KafkaListenerEndpointRegistry listeners) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.transaction = transaction;
        this.properties = properties;
        this.admin = admin;
        this.listeners = listeners;
    }

    @Scheduled(
            fixedDelayString = "${counterpost.events.publish-interval}",
            scheduler = KafkaConfiguration.OUTBOX_SCHEDULER)
    void run() {
        try {
            connect();
            int published;
            do {
                published = transaction.execute(status -> publishBatch());
            } while (published == BATCH);
        } catch (RuntimeException e) {
            // Look at the topics again: the broker may have come back without them.
            connected = false;
            log.warn("Events stay in the outbox and are sent again: {}", e.toString());
        }
    }

    /** Kafka may be away when the service starts. Topics and consumers therefore wait for it here, and money does not. */
    private void connect() {
        if (connected) {
            return;
        }
        admin.initialize();
        listeners.getListenerContainers().stream()
                .filter(container -> !container.isRunning())
                .forEach(MessageListenerContainer::start);
        connected = true;
    }

    private int publishBatch() {
        if (!outbox.becomePublisher()) {
            return 0;
        }
        List<Outbox.Waiting> events = outbox.waiting(BATCH);
        if (events.isEmpty()) {
            return 0;
        }
        List<CompletableFuture<SendResult<String, String>>> sent = new ArrayList<>(events.size());
        kafka.executeInTransaction(operations -> {
            for (Outbox.Waiting event : events) {
                sent.add(operations.send(record(event)));
            }
            return true;
        });
        // The Kafka transaction has committed, so every future is complete.
        List<Outbox.Published> published = new ArrayList<>(events.size());
        for (int i = 0; i < events.size(); i++) {
            var metadata = sent.get(i).join().getRecordMetadata();
            published.add(new Outbox.Published(events.get(i).seq(), metadata.partition(), metadata.offset()));
        }
        outbox.markPublished(published);
        return events.size();
    }

    private ProducerRecord<String, String> record(Outbox.Waiting event) {
        ProducerRecord<String, String> record = new ProducerRecord<>(properties.topic(), event.key(), event.payload());
        record.headers().add("event-id", event.id().getBytes(StandardCharsets.UTF_8));
        record.headers().add("event-type", event.type().getBytes(StandardCharsets.UTF_8));
        if (event.traceparent() != null) {
            record.headers().add("traceparent", event.traceparent().getBytes(StandardCharsets.UTF_8));
        }
        return record;
    }
}
