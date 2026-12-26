package dev.counterpost.activity;

import java.math.BigInteger;
import java.time.LocalDate;

/** Money that went in and out of an account on one UTC day, in minor units. */
public record DailyActivity(LocalDate day, String currency, BigInteger credits, BigInteger debits, long entries) {}
