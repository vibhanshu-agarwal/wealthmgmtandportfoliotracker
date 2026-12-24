package com.wealth.portfolio.application.port.in;

import com.wealth.portfolio.domain.composition.StoredPortfolio;

import java.util.List;

/** A user's portfolios with their holdings. */
public interface GetPortfolios {

    /** Throws {@code UserNotFoundException} for a UUID that belongs to no user. */
    List<StoredPortfolio> getByUserId(String userId);
}
