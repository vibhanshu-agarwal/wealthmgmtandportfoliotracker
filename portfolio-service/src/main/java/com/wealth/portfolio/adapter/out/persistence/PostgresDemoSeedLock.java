package com.wealth.portfolio.adapter.out.persistence;

import com.wealth.portfolio.application.port.out.DemoSeedLock;
import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import org.springframework.stereotype.Component;

import java.sql.PreparedStatement;

/** Locks through the Hibernate session, so the lock is on the transaction's own connection. */
@Component
public class PostgresDemoSeedLock implements DemoSeedLock {

    /**
     * Transaction-scoped advisory lock key. CRC32 of UTF-8
     * {@code "com.wealth.portfolio.seed.demo-portfolio"} (unsigned). Fixed across replicas;
     * not derived from hostname, catalog, or user id.
     */
    public static final long ADVISORY_LOCK_KEY = 4014252457L;

    private final EntityManager entityManager;

    public PostgresDemoSeedLock(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public void acquire() {
        Session session = entityManager.unwrap(Session.class);
        session.doWork(this::pgAdvisoryXactLock);
    }

    private void pgAdvisoryXactLock(java.sql.Connection connection) throws java.sql.SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT pg_advisory_xact_lock(?)")) {
            ps.setLong(1, ADVISORY_LOCK_KEY);
            ps.execute();
        }
    }
}
