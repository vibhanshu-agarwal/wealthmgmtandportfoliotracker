package com.wealth.portfolio.config;

import com.wealth.portfolio.adapter.out.persistence.AssetHoldingRepository;
import com.wealth.portfolio.adapter.out.persistence.Portfolio;
import com.wealth.portfolio.adapter.out.persistence.PortfolioRepository;
import com.wealth.portfolio.adapter.out.persistence.diagnostics.SpecA912StartupTransactionDiagnostics;
import com.wealth.portfolio.application.port.out.DemoSeedLock;
import com.wealth.portfolio.application.service.demo.DemoPortfolioInitializer;
import com.wealth.portfolio.application.service.demo.DemoProperties;
import com.wealth.portfolio.application.service.demo.PortfolioSeedService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static com.wealth.portfolio.application.service.demo.DemoPortfolioInitializer.DEMO_USER_ID;

/**
 * Runs {@link DemoPortfolioInitializer} at start-up. Shipped gated off
 * ({@code app.demo.seed-on-startup=false}); activated at cutover checkpoint 9.12.
 *
 * <p>When the gate is false this runner returns immediately — no lock, no read, no compare.
 * When {@code APP_DEMO_TX_DIAGNOSTICS=true} with the gate still false, an initializer-shaped
 * rollback probe runs instead (no {@link PortfolioSeedService#seed(String, long)}). Both flags true
 * fails closed before any database work.
 */
@Component
public class DemoPortfolioStartupRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoPortfolioStartupRunner.class);

    private final DemoProperties demoProperties;
    private final DemoPortfolioInitializer initializer;
    private final DemoSeedLock seedLock;
    private final PortfolioRepository portfolioRepository;
    private final AssetHoldingRepository assetHoldingRepository;
    private final PortfolioSeedService seedService;
    private final TransactionTemplate transactionTemplate;
    private final SpecA912StartupTransactionDiagnostics txDiagnostics;
    private final String replicaId;

    public DemoPortfolioStartupRunner(DemoProperties demoProperties,
                                      DemoPortfolioInitializer initializer,
                                      DemoSeedLock seedLock,
                                      PortfolioRepository portfolioRepository,
                                      AssetHoldingRepository assetHoldingRepository,
                                      PortfolioSeedService seedService,
                                      PlatformTransactionManager transactionManager,
                                      SpecA912StartupTransactionDiagnostics txDiagnostics) {
        this.demoProperties = demoProperties;
        this.initializer = initializer;
        this.seedLock = seedLock;
        this.portfolioRepository = portfolioRepository;
        this.assetHoldingRepository = assetHoldingRepository;
        this.seedService = seedService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.txDiagnostics = txDiagnostics;
        this.replicaId = DemoPortfolioInitializer.resolveReplicaId();
    }

    @Override
    public void run(ApplicationArguments args) {
        if (SpecA912StartupTransactionDiagnostics.rejectBothFlags(demoProperties.seedOnStartup())) {
            log.error(
                    "event=spec_a912_tx_diag_rejected reason=APP_DEMO_TX_DIAGNOSTICS and seed-on-startup both enabled");
            return;
        }

        txDiagnostics.captureSpring("run-entry", null);

        if (SpecA912StartupTransactionDiagnostics.diagnosticsOnly(demoProperties.seedOnStartup())) {
            runRollbackProbe();
            return;
        }

        if (!demoProperties.seedOnStartup()) {
            return;
        }

        initializer.converge();
    }

    /**
     * Initializer-shaped, non-mutating rollback probe for Spec A 9.12 RCA. Never calls
     * {@link PortfolioSeedService#seed(String, long)}; probe failures are logged and swallowed.
     */
    void runRollbackProbe() {
        txDiagnostics.captureSpring("probe-before-transaction-template", null);
        try {
            SpecA912StartupTransactionDiagnostics.DmlProbeOutcome dmlOutcome =
                    transactionTemplate.execute(
                            status -> {
                                txDiagnostics.captureSpring("probe-inside-transaction-template", status);
                                seedLock.acquire();
                                txDiagnostics.captureJdbcInTransaction("probe-after-advisory-lock");
                                List<Portfolio> portfolios = portfolioRepository.findByUserId(DEMO_USER_ID);
                                txDiagnostics.captureJdbcInTransaction("probe-after-findByUserId");
                                portfolios.stream()
                                        .findFirst()
                                        .ifPresent(assetHoldingRepository::findByPortfolio);
                                txDiagnostics.captureJdbcInTransaction("probe-after-findByPortfolio");
                                seedService.desiredHoldings(DEMO_USER_ID);
                                txDiagnostics.captureJdbcInTransaction("probe-after-desiredHoldings");
                                SpecA912StartupTransactionDiagnostics.DmlProbeOutcome outcome =
                                        txDiagnostics.runDmlProbe("probe-before-dml-probe");
                                status.setRollbackOnly();
                                return outcome;
                            });
            log.info(
                    "event=spec_a912_tx_probe_complete replica={} dmlProbeOutcome={} transactionRollbackOnly=true",
                    replicaId,
                    dmlOutcome != null ? dmlOutcome : SpecA912StartupTransactionDiagnostics.DmlProbeOutcome.SKIPPED);
        } catch (RuntimeException ex) {
            log.error(
                    "event=spec_a912_tx_probe_failed replica={} cause={}: {}",
                    replicaId,
                    ex.getClass().getSimpleName(),
                    ex.getMessage());
        }
    }
}
