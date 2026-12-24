package com.wealth.portfolio.application.port.in;

import com.wealth.portfolio.domain.composition.StoredPortfolio;

/** Puts the demo user's portfolio back to its starting state. */
public interface ResetDemoPortfolio {

    StoredPortfolio reset(long expectedVersion);
}
