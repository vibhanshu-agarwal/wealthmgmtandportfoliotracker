package com.wealth.portfolio.application.port.out;

import com.wealth.portfolio.domain.composition.DesiredHoldingState;
import com.wealth.portfolio.domain.composition.StoredPortfolio;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Loads and saves portfolios. The caller owns the transaction. */
public interface PortfolioStore {

    List<StoredPortfolio> findByUserId(String userId);

    Optional<StoredPortfolio> findById(UUID id);

    /** Does not read the holdings, so it also works outside a transaction. */
    Optional<Long> findVersionByUserId(String userId);

    /** Does not read the holdings, so it also works outside a transaction. */
    Optional<Long> findVersionById(UUID id);

    boolean existsByUserId(String userId);

    boolean userExists(UUID userId);

    /** Throws {@code PortfolioVersionConflictException} when the user already has a portfolio. */
    StoredPortfolio create(String userId);

    /**
     * Replaces all holdings and raises the version by one. Throws
     * {@code PortfolioVersionConflictException} when the saved version is not {@code expectedVersion}.
     */
    StoredPortfolio replaceHoldings(UUID id, long expectedVersion, List<DesiredHoldingState> desired);
}
