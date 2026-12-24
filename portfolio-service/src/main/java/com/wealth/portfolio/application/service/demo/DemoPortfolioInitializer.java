package com.wealth.portfolio.application.service.demo;

import com.wealth.portfolio.domain.composition.StoredPortfolio;
import com.wealth.portfolio.domain.composition.StoredHolding;
import com.wealth.portfolio.domain.composition.HoldingSnapshot;
import com.wealth.portfolio.application.port.out.PortfolioStore;
import com.wealth.portfolio.application.port.out.DemoSeedLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Converges the demo account's portfolio to the deterministic desired state derived from
 * the active catalog. {@code DemoPortfolioStartupRunner} calls it at start-up when
 * {@code app.demo.seed-on-startup} is true.
 */
@Component
public class DemoPortfolioInitializer {

    /**
     * Showcase demo user from {@code V15__Reconcile_Auth_Seed_Users.sql}. Hard-coded: a
     * configurable demo user is one typo away from seeding a real account.
     */
    public static final String DEMO_USER_ID = "00000000-0000-0000-0000-0000000d3110";

    private static final Logger log = LoggerFactory.getLogger(DemoPortfolioInitializer.class);

    public enum Outcome { SEEDED, CONVERGED }

    private final PortfolioStore portfolioStore;
    private final DemoSeedLock seedLock;
    private final PortfolioSeedService seedService;
    private final TransactionTemplate transactionTemplate;
    private final String replicaId;

    public DemoPortfolioInitializer(PortfolioStore portfolioStore,
                                    DemoSeedLock seedLock,
                                    PortfolioSeedService seedService,
                                    PlatformTransactionManager transactionManager) {
        this.portfolioStore = portfolioStore;
        this.seedLock = seedLock;
        this.seedService = seedService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.replicaId = resolveReplicaId();
    }

    /**
     * Compare-then-maybe-seed under {@code pg_advisory_xact_lock}. Safe to call from tests
     * with the gate off: the gate is in {@code DemoPortfolioStartupRunner}.
     */
    public Outcome converge() {
        return transactionTemplate.execute(status -> convergeInTransaction());
    }

    Outcome convergeInTransaction() {
        seedLock.acquire();
        List<StoredPortfolio> portfolios = portfolioStore.findByUserId(DEMO_USER_ID);
        List<PortfolioSeedService.DesiredHolding> desired = seedService.desiredHoldings(DEMO_USER_ID);
        if (portfolios.size() == 1
                && matchesDesired(
                        portfolios.get(0).holdings().stream().map(StoredHolding::state).toList(), desired)) {
            log.info("event=demo_portfolio_converged replica={} userId={}", replicaId, DEMO_USER_ID);
            return Outcome.CONVERGED;
        }
        // Freeze the version from the portfolio this eligibility decision already observed.
        // Zero means observed absence, never "unknown": re-reading here would let an edit that
        // committed between the decision and the write be silently overwritten, so the seed
        // must carry the stale observation and lose that race rather than win it.
        long observedVersion = portfolios.isEmpty() ? 0L : portfolios.get(0).version();
        seedService.seed(DEMO_USER_ID, observedVersion);
        log.info("event=demo_portfolio_seeded replica={} userId={} expectedVersion={}",
                replicaId, DEMO_USER_ID, observedVersion);
        return Outcome.SEEDED;
    }

    static boolean matchesDesired(List<HoldingSnapshot> actual,
                                  List<PortfolioSeedService.DesiredHolding> desired) {
        Set<String> desiredTickers = desired.stream()
                .map(PortfolioSeedService.DesiredHolding::ticker)
                .collect(Collectors.toUnmodifiableSet());
        Set<String> actualTickers = actual.stream()
                .map(HoldingSnapshot::ticker)
                .collect(Collectors.toSet());
        if (!actualTickers.equals(desiredTickers)) {
            return false;
        }
        Map<String, PortfolioSeedService.DesiredHolding> byTicker = desired.stream()
                .collect(Collectors.toUnmodifiableMap(
                        PortfolioSeedService.DesiredHolding::ticker, d -> d));
        for (HoldingSnapshot holding : actual) {
            PortfolioSeedService.DesiredHolding expected = byTicker.get(holding.ticker());
            if (!holdingMatches(holding, expected)) {
                return false;
            }
        }
        return true;
    }

    private static boolean holdingMatches(HoldingSnapshot actual,
                                          PortfolioSeedService.DesiredHolding expected) {
        return actual.quantity() != null
                && actual.quantity().compareTo(expected.quantity()) == 0
                && actual.avgCostBasis() != null
                && actual.avgCostBasis().compareTo(expected.avgCostBasis()) == 0
                && Objects.equals(expected.costBasisCurrency(), actual.costBasisCurrency())
                && "SEED".equals(actual.costBasisSource())
                && actual.costBasisAsOf() != null
                && actual.costBasisAsOf().truncatedTo(java.time.temporal.ChronoUnit.MILLIS)
                        .equals(expected.costBasisAsOf().truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
    }

    public static String resolveReplicaId() {
        String replica = System.getenv("CONTAINER_APP_REPLICA_NAME");
        if (replica == null || replica.isBlank()) {
            replica = System.getenv("HOSTNAME");
        }
        if (replica == null || replica.isBlank()) {
            replica = "unknown";
        }
        return replica;
    }
}
