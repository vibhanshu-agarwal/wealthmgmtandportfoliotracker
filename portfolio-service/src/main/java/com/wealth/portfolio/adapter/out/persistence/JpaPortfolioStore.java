package com.wealth.portfolio.adapter.out.persistence;

import com.wealth.portfolio.application.port.out.PortfolioStore;
import com.wealth.portfolio.domain.composition.DesiredHoldingState;
import com.wealth.portfolio.domain.composition.HoldingSnapshot;
import com.wealth.portfolio.domain.composition.PortfolioVersionConflictException;
import com.wealth.portfolio.domain.composition.QuantityDomain;
import com.wealth.portfolio.domain.composition.QuantityOutOfDomainException;
import com.wealth.portfolio.domain.composition.StoredHolding;
import com.wealth.portfolio.domain.composition.StoredPortfolio;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Has no {@code @Transactional} on purpose: the use case decides what belongs in one transaction.
 *
 * <p>{@link #replaceHoldings} writes in a fixed order: raise the version, delete, insert. The
 * version update locks the row, so a second writer waits and then fails on the version.
 */
@Component
public class JpaPortfolioStore implements PortfolioStore {

    static final String UQ_PORTFOLIOS_USER_ID = "uq_portfolios_user_id";
    static final String CHK_ASSET_HOLDINGS_QUANTITY_POSITIVE =
            "chk_asset_holdings_quantity_positive";

    private final PortfolioRepository portfolioRepository;
    private final UserRepository userRepository;
    private final JdbcTemplate jdbcTemplate;
    private final EntityManager entityManager;
    private final Clock clock;

    public JpaPortfolioStore(
            PortfolioRepository portfolioRepository,
            UserRepository userRepository,
            JdbcTemplate jdbcTemplate,
            EntityManager entityManager,
            Clock clock) {
        this.portfolioRepository = portfolioRepository;
        this.userRepository = userRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    @Override
    public List<StoredPortfolio> findByUserId(String userId) {
        return portfolioRepository.findByUserId(userId).stream()
                .map(JpaPortfolioStore::toStored)
                .toList();
    }

    @Override
    public Optional<StoredPortfolio> findById(UUID id) {
        return portfolioRepository.findById(id).map(JpaPortfolioStore::toStored);
    }

    @Override
    public Optional<Long> findVersionByUserId(String userId) {
        return portfolioRepository.findByUserId(userId).stream()
                .findFirst()
                .map(Portfolio::getVersion);
    }

    @Override
    public Optional<Long> findVersionById(UUID id) {
        return portfolioRepository.findById(id).map(Portfolio::getVersion);
    }

    @Override
    public boolean existsByUserId(String userId) {
        return portfolioRepository.existsByUserId(userId);
    }

    @Override
    public boolean userExists(UUID userId) {
        return userRepository.existsById(userId);
    }

    @Override
    public StoredPortfolio create(String userId) {
        try {
            return toStored(portfolioRepository.saveAndFlush(new Portfolio(userId)));
        } catch (DataIntegrityViolationException e) {
            if (isNamedConstraint(e, UQ_PORTFOLIOS_USER_ID)) {
                throw PortfolioVersionConflictException.unresolvedForUser(userId);
            }
            throw e;
        }
    }

    @Override
    public StoredPortfolio replaceHoldings(
            UUID id, long expectedVersion, List<DesiredHoldingState> desired) {
        Portfolio portfolio = portfolioRepository.findById(id).orElseThrow();
        forceParentTransition(portfolio, expectedVersion);
        applyChildren(portfolio, desired);
        flushChildrenOrTranslateQuantityCheck(desired);
        entityManager.refresh(portfolio);
        return toStored(portfolio);
    }

    private static StoredPortfolio toStored(Portfolio portfolio) {
        return new StoredPortfolio(
                portfolio.getId(),
                portfolio.getUserId(),
                portfolio.getCreatedAt(),
                portfolio.getUpdatedAt(),
                portfolio.getVersion(),
                portfolio.getHoldings().stream()
                        .map(h -> new StoredHolding(h.getId(), snapshotOf(h)))
                        .toList());
    }

    private static HoldingSnapshot snapshotOf(AssetHolding holding) {
        return new HoldingSnapshot(
                holding.getAssetTicker(),
                holding.getQuantity(),
                holding.getAvgCostBasis(),
                holding.getCostBasisCurrency(),
                holding.getCostBasisSource(),
                holding.getCostBasisAsOf());
    }

    /**
     * Flush child DML and translate only the named quantity CHECK into {@link
     * QuantityOutOfDomainException}. Unrelated integrity faults propagate unchanged so they cannot
     * be misreported as {@code portfolio_version_conflict}.
     */
    private void flushChildrenOrTranslateQuantityCheck(List<DesiredHoldingState> desired) {
        try {
            entityManager.flush();
        } catch (RuntimeException e) {
            if (isNamedConstraint(e, CHK_ASSET_HOLDINGS_QUANTITY_POSITIVE)) {
                LinkedHashSet<String> offenders = new LinkedHashSet<>();
                for (DesiredHoldingState d : desired) {
                    if (!QuantityDomain.isValid(d.quantity())) {
                        offenders.add(d.ticker());
                    }
                }
                if (offenders.isEmpty()) {
                    for (DesiredHoldingState d : desired) {
                        offenders.add(d.ticker());
                    }
                }
                throw new QuantityOutOfDomainException(List.copyOf(offenders));
            }
            throw e;
        }
    }

    private void forceParentTransition(Portfolio portfolio, long expectedVersion) {
        // Bind UTC wall time as LocalDateTime so TIMESTAMP WITHOUT TIME ZONE is not shifted by
        // the JVM default zone (Timestamp.from(Instant) would be).
        LocalDateTime transitionAt =
                LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        int updated =
                jdbcTemplate.update(
                        """
                        UPDATE portfolios
                           SET version = version + 1,
                               updated_at = GREATEST(?, updated_at + INTERVAL '1 microsecond')
                         WHERE id = ? AND version = ?
                        """,
                        transitionAt,
                        portfolio.getId(),
                        expectedVersion);
        if (updated != 1) {
            throw PortfolioVersionConflictException.unresolvedForPortfolio(portfolio.getId());
        }
        entityManager.refresh(portfolio);
    }

    private void applyChildren(Portfolio portfolio, List<DesiredHoldingState> desired) {
        portfolio.getHoldings().clear();
        // Flush deletes before inserts so UNIQUE(portfolio_id, asset_ticker) is not violated
        // when a retained ticker is rewritten in the same flush cycle.
        entityManager.flush();
        List<AssetHolding> next = new ArrayList<>(desired.size());
        for (DesiredHoldingState d : desired) {
            AssetHolding holding = new AssetHolding(portfolio, d.ticker(), d.quantity());
            holding.setAvgCostBasis(d.avgCostBasis());
            holding.setCostBasisCurrency(d.costBasisCurrency());
            holding.setCostBasisSource(d.costBasisSource());
            holding.setCostBasisAsOf(d.costBasisAsOf());
            next.add(holding);
        }
        for (AssetHolding holding : next) {
            portfolio.addHolding(holding);
        }
    }

    /**
     * True only when a structured PostgreSQL/Hibernate constraint name matches {@code name}.
     * Message-substring matching is deliberately rejected so an unrelated integrity fault cannot
     * be misreported as {@code portfolio_version_conflict}.
     */
    static boolean isNamedConstraint(DataIntegrityViolationException e, String name) {
        return isNamedConstraint((Throwable) e, name);
    }

    /**
     * True only when a structured PostgreSQL/Hibernate constraint name matches {@code name}.
     * Walks any throwable chain so {@code EntityManager#flush} failures are covered the same way as
     * Spring-translated repository writes.
     */
    static boolean isNamedConstraint(Throwable e, String name) {
        Throwable cause = e;
        while (cause != null) {
            if (cause instanceof ConstraintViolationException cve
                    && constraintNameMatches(cve.getConstraintName(), name)) {
                return true;
            }
            if (cause instanceof PSQLException psql) {
                ServerErrorMessage serverError = psql.getServerErrorMessage();
                if (serverError != null
                        && constraintNameMatches(serverError.getConstraint(), name)) {
                    return true;
                }
            }
            cause = cause.getCause();
        }
        return false;
    }

    static boolean constraintNameMatches(String actual, String expected) {
        if (actual == null || expected == null) {
            return false;
        }
        String bare =
                actual.contains(".")
                        ? actual.substring(actual.lastIndexOf('.') + 1)
                        : actual;
        return bare.equalsIgnoreCase(expected);
    }
}
