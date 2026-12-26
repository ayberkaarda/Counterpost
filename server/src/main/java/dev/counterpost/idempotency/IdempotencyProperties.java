package dev.counterpost.idempotency;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** @param retention how long a key is remembered; a request repeated later counts as new */
@ConfigurationProperties("counterpost.idempotency")
record IdempotencyProperties(@DefaultValue("30d") Duration retention) {}
