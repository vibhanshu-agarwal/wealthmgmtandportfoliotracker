package com.wealth.market.application.port.in;

public interface RelayPriceEvents {

    /** Sends every waiting price event to Kafka, and stops early if Kafka cannot be reached. */
    RelayResult relay();

    record RelayResult(int sent, int parked, long waiting) {}
}
