package com.wealth.portfolio.application.port.out;

/** Lets one replica at a time bring the demo portfolio back to its starting state. */
public interface DemoSeedLock {

    /** Waits for the lock and holds it until the current transaction ends. */
    void acquire();
}
