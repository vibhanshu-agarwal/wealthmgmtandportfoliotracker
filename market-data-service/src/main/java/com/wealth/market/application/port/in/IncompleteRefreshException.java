package com.wealth.market.application.port.in;

/** The refresh ran to its end, but a part of its work is not done. What was saved stays saved. */
public class IncompleteRefreshException extends RuntimeException {

    public IncompleteRefreshException(String message) {
        super(message);
    }
}
