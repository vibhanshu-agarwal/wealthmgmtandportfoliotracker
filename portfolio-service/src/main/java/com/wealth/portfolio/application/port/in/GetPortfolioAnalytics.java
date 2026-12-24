package com.wealth.portfolio.application.port.in;

/** Profit, price changes and performance of a user's holdings. */
public interface GetPortfolioAnalytics {

    PortfolioAnalyticsDto getAnalytics(String userId);
}
