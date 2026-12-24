package com.wealth.portfolio.application.port.in;

import java.util.UUID;

/** The saved version of a portfolio, or 0 when there is none. */
public interface GetPortfolioVersion {

    long byUserId(String userId);

    long byPortfolioId(UUID portfolioId);
}
