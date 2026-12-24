package com.wealth.market.application.port.out;

/** Kafka will never accept this event, however often it is sent. */
public class EventRejectedException extends RuntimeException {

    public EventRejectedException(Throwable cause) {
        super(cause.getMessage(), cause);
    }
}
