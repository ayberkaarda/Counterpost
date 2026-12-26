package dev.counterpost.events;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Deletes published events and the memory of consumers after the retention period. */
@Component
class EventCleanup {

    private static final Logger log = LoggerFactory.getLogger(EventCleanup.class);

    private final Outbox outbox;
    private final ProcessedEvents processed;
    private final EventProperties properties;

    EventCleanup(Outbox outbox, ProcessedEvents processed, EventProperties properties) {
        this.outbox = outbox;
        this.processed = processed;
        this.properties = properties;
    }

    @Scheduled(cron = "0 37 * * * *")
    void run() {
        int events = outbox.deletePublishedBefore(properties.retention());
        int memory = processed.deleteOlderThan(properties.retention());
        if (events + memory > 0) {
            log.info("Deleted {} published events and {} consumer records", events, memory);
        }
    }
}
