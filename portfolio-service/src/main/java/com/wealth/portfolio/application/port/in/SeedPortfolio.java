package com.wealth.portfolio.application.port.in;

import java.util.UUID;

/** Gives a user the standard test portfolio: one holding for each active ticker. */
public interface SeedPortfolio {

    SeedResult seed(String userId, long expectedVersion);

    record SeedResult(UUID portfolioId, int holdingsInserted) {}
}
