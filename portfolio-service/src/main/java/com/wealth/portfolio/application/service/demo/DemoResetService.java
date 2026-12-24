package com.wealth.portfolio.application.service.demo;

import com.wealth.portfolio.domain.composition.StoredPortfolio;
import com.wealth.portfolio.application.port.out.PortfolioStore;
import com.wealth.portfolio.application.port.in.ResetDemoPortfolio;
import com.wealth.portfolio.adapter.out.persistence.Portfolio;
import com.wealth.portfolio.application.service.SeedTickerRegistry;
import com.wealth.portfolio.application.service.composition.GoldenStateTuplePreparer;
import com.wealth.portfolio.application.service.composition.HoldingReplacementService;
import com.wealth.portfolio.domain.composition.CompositionResult;
import io.micrometer.tracing.Tracer;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Orchestrates identity-preserving demo portfolio reset via B1's replacement primitive.
 *
 * <p>The demo UUID is compiled in; callers supply only {@code expectedVersion}. No version re-read,
 * conflict retry, or presence coupling occurs on this path.
 */
@Service
public class DemoResetService implements ResetDemoPortfolio {

    private static final Logger log = LoggerFactory.getLogger(DemoResetService.class);

    public static final String DEMO_USER_ID = DemoPortfolioInitializer.DEMO_USER_ID;

    private final HoldingReplacementService replacementService;
    private final PortfolioStore portfolioStore;
    private final SeedTickerRegistry seedTickerRegistry;
    private final DemoProperties demoProperties;
    private final Tracer tracer;

    public DemoResetService(
            HoldingReplacementService replacementService,
            PortfolioStore portfolioStore,
            SeedTickerRegistry seedTickerRegistry,
            DemoProperties demoProperties,
            Tracer tracer) {
        this.replacementService = replacementService;
        this.portfolioStore = portfolioStore;
        this.seedTickerRegistry = seedTickerRegistry;
        this.demoProperties = demoProperties;
        this.tracer = tracer;
    }

    @Override
    @Transactional
    public StoredPortfolio reset(long expectedVersion) {
        GoldenStateTuplePreparer preparer =
                new GoldenStateTuplePreparer(
                        seedTickerRegistry, DEMO_USER_ID, demoProperties.costBasisAnchor());

        CompositionResult result =
                replacementService.replace(DEMO_USER_ID, expectedVersion, List.of(), preparer);

        StoredPortfolio portfolio =
                portfolioStore
                        .findById(result.portfolioId())
                        .orElseThrow(
                                () ->
                                        new IllegalStateException(
                                                "Portfolio missing after reset: "
                                                        + result.portfolioId()));

        if (portfolio.version() != result.version()
                || !portfolio.id().equals(result.portfolioId())) {
            throw new IllegalStateException(
                    "Response projection disagrees with replacement result");
        }

        registerSuccessLogAfterCommit(result.version());
        return portfolio;
    }

    private void registerSuccessLogAfterCommit(long version) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        String traceId = activeTraceId();
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        String previousTraceId = MDC.get("traceId");
                        if (traceId != null) {
                            MDC.put("traceId", traceId);
                        }
                        try {
                            log.info("event=demo_reset_succeeded version={}", version);
                        } finally {
                            if (traceId != null) {
                                if (previousTraceId != null) {
                                    MDC.put("traceId", previousTraceId);
                                } else {
                                    MDC.remove("traceId");
                                }
                            }
                        }
                    }
                });
    }

    private String activeTraceId() {
        var context = tracer.currentTraceContext().context();
        if (context != null) {
            return context.traceId();
        }
        return MDC.get("traceId");
    }
}
