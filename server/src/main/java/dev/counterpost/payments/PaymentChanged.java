package dev.counterpost.payments;

import dev.counterpost.ledger.PostedTransaction;

/** The data of the events about a payment. The transaction is null if no money moved. */
record PaymentChanged(PaymentView payment, PostedTransaction transaction) {}
