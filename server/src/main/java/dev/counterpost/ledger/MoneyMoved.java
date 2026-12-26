package dev.counterpost.ledger;

/** The data of every event about a movement outside a payment. */
record MoneyMoved(PostedTransaction transaction) {}
