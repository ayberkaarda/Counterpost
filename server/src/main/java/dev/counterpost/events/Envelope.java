package dev.counterpost.events;

import java.time.Instant;

/**
 * The JSON value of every Kafka record.
 *
 * @param id unique; a consumer that sees it again must ignore the record
 */
public record Envelope<T>(String id, String type, Instant occurredAt, T data) {}
