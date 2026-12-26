package dev.counterpost.payments;

import java.util.List;

public record Timeline(PaymentView payment, List<TimelineEvent> events) {}
