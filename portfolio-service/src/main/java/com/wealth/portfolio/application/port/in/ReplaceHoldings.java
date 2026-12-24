package com.wealth.portfolio.application.port.in;

import com.wealth.portfolio.domain.composition.RawIntent;
import com.wealth.portfolio.domain.composition.StoredPortfolio;

import java.util.List;

/** Replaces all holdings of the user's portfolio, and creates the portfolio when there is none. */
public interface ReplaceHoldings {

    /** Throws {@code PortfolioVersionConflictException} when {@code expectedVersion} is out of date. */
    Outcome replace(String userId, long expectedVersion, List<RawIntent> intents);

    record Outcome(StoredPortfolio portfolio, boolean created) {}
}
