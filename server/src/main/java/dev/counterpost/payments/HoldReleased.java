package dev.counterpost.payments;

/** Money that is available to the payer again without having moved. */
record HoldReleased(String paymentId, String accountId, long amount, String currency) {}
