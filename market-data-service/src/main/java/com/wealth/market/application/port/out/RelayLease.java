package com.wealth.market.application.port.out;

import java.time.Duration;

/** Lets one relay work at a time. The lease runs out by itself, so a crashed relay blocks nobody for long. */
public interface RelayLease {

    /** Takes the lease, or extends it if the owner already has it. */
    boolean acquire(String owner, Duration length);

    void release(String owner);
}
