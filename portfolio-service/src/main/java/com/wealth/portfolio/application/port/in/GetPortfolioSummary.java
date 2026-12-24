package com.wealth.portfolio.application.port.in;

/** The total value of a user's holdings. */
public interface GetPortfolioSummary {

    PortfolioSummary getSummary(String userId);
}
