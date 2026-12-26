package dev.counterpost.events;

import dev.counterpost.web.SqlStates;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.util.backoff.ExponentialBackOff;
import org.springframework.util.backoff.FixedBackOff;

@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty("counterpost.events.enabled")
class KafkaConfiguration {

    static final String OUTBOX_TEMPLATE = "outboxKafkaTemplate";

    static final String OUTBOX_SCHEDULER = "outboxScheduler";

    static final int PARTITIONS = 6;

    private static final Logger log = LoggerFactory.getLogger(KafkaConfiguration.class);

    @Bean
    KafkaAdmin.NewTopics topics(EventProperties properties) {
        String retention = String.valueOf(properties.retention().toMillis());
        NewTopic events = TopicBuilder.name(properties.topic())
                .partitions(PARTITIONS)
                .config(TopicConfig.RETENTION_MS_CONFIG, retention)
                .build();
        NewTopic dead = TopicBuilder.name(deadLetterTopic(properties.topic()))
                .partitions(PARTITIONS)
                .config(TopicConfig.RETENTION_MS_CONFIG, retention)
                // A dead record is larger than the original, because it carries the reason.
                .config(TopicConfig.MAX_MESSAGE_BYTES_CONFIG, "2097152")
                .build();
        return new KafkaAdmin.NewTopics(events, dead);
    }

    /** A thread of its own: a slow or absent Kafka must not hold up other jobs, such as the release of expired holds. */
    @Bean(name = OUTBOX_SCHEDULER, defaultCandidate = false)
    ThreadPoolTaskScheduler outboxScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("outbox-");
        return scheduler;
    }

    /** For everything except the outbox: records that are sent on their own. */
    @Bean
    KafkaTemplate<String, String> kafkaTemplate(ProducerFactory<String, String> producers) {
        return new KafkaTemplate<>(producers);
    }

    /**
     * Sends in Kafka transactions. The transactional ID is unique to this process: only one publisher works at a time
     * thanks to a database lock, and a late duplicate from an older one is harmless.
     */
    @Bean(OUTBOX_TEMPLATE)
    KafkaTemplate<String, String> outboxKafkaTemplate(ProducerFactory<String, String> producers) {
        var transactional =
                (DefaultKafkaProducerFactory<String, String>) producers.copyWithConfigurationOverride(Map.of());
        transactional.setTransactionIdPrefix("counterpost-outbox-" + UUID.randomUUID() + "-");
        return new KafkaTemplate<>(transactional);
    }

    /**
     * A database that is away is waited for, because skipping events would falsify the read model. Anything else is
     * tried again briefly and then moved to the dead-letter topic, so that one bad record does not stop its partition.
     */
    @Bean
    DefaultErrorHandler consumerErrors(KafkaTemplate<String, String> kafkaTemplate, EventProperties properties) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate, (record, error) -> {
            log.error(
                    "Moved {}-{}@{} to the dead-letter topic",
                    record.topic(),
                    record.partition(),
                    record.offset(),
                    error);
            return new org.apache.kafka.common.TopicPartition(deadLetterTopic(record.topic()), record.partition());
        });
        recoverer.excludeHeader(DeadLetterPublishingRecoverer.HeaderNames.HeadersToAdd.EX_STACKTRACE);
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, new FixedBackOff(200, 3));
        ExponentialBackOff untilTheDatabaseIsBack = new ExponentialBackOff(200, 2);
        untilTheDatabaseIsBack.setMaxInterval(10_000);
        handler.setBackOffFunction((record, error) -> isDatabaseTrouble(error) ? untilTheDatabaseIsBack : null);
        return handler;
    }

    /** Only trouble that passes by itself. An error that the record causes would come back forever. */
    private static boolean isDatabaseTrouble(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof DataAccessResourceFailureException
                    || cause instanceof TransientDataAccessException
                    || cause instanceof RecoverableDataAccessException
                    || cause instanceof CannotCreateTransactionException) {
                return true;
            }
        }
        return SqlStates.LOCK_TIMEOUT.equals(SqlStates.of(error));
    }

    static String deadLetterTopic(String topic) {
        return topic + ".dead";
    }
}
