package com.wealth.insight.adapter.in.messaging;

/** A price event without a ticker or without a positive price. Another try would not help. */
final class MalformedEventException extends RuntimeException {

    MalformedEventException(String message) {
        super(message);
    }
}
