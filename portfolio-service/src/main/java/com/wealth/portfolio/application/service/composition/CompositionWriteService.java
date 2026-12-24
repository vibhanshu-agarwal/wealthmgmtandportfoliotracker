package com.wealth.portfolio.application.service.composition;

import com.wealth.portfolio.domain.composition.StoredPortfolio;
import com.wealth.portfolio.domain.composition.StoredHolding;
import com.wealth.portfolio.application.port.out.PortfolioStore;
import com.wealth.portfolio.application.port.in.ReplaceHoldings;
import com.wealth.portfolio.adapter.out.persistence.Portfolio;
import com.wealth.portfolio.domain.composition.CompositionResult;
import com.wealth.portfolio.domain.composition.DesiredHoldingState;
import com.wealth.portfolio.domain.composition.QuantityDomain;
import com.wealth.portfolio.domain.composition.RawIntent;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Replaces the holdings once, then loads the saved portfolio and compares it with the result in the
 * same transaction. A mismatch throws, so the save is rolled back.
 */
@Service
public class CompositionWriteService implements ReplaceHoldings {

    private final HoldingReplacementService replacementService;
    private final CompositionTuplePreparer compositionTuplePreparer;
    private final PortfolioStore portfolioStore;

    public CompositionWriteService(
            HoldingReplacementService replacementService,
            CompositionTuplePreparer compositionTuplePreparer,
            PortfolioStore portfolioStore) {
        this.replacementService = replacementService;
        this.compositionTuplePreparer = compositionTuplePreparer;
        this.portfolioStore = portfolioStore;
    }

    @Override
    @Transactional
    public Outcome replace(String userId, long expectedVersion, List<RawIntent> intents) {
        CompositionResult result =
                replacementService.replace(
                        userId, expectedVersion, intents, compositionTuplePreparer);

        StoredPortfolio portfolio =
                portfolioStore
                        .findById(result.portfolioId())
                        .orElseThrow(
                                () ->
                                        new IllegalStateException(
                                                "Portfolio missing after composition replace: "
                                                        + result.portfolioId()));

        assertProjectionMatches(portfolio, result);
        return new Outcome(portfolio, result.created());
    }

    private static void assertProjectionMatches(StoredPortfolio saved, CompositionResult result) {
        if (!Objects.equals(saved.id(), result.portfolioId())
                || !Objects.equals(saved.userId(), result.userId())
                || saved.version() != result.version()
                || !Objects.equals(saved.createdAt(), result.createdAt())
                || !Objects.equals(saved.updatedAt(), result.updatedAt())
                || !holdingSetsAgree(saved, result)) {
            throw new IllegalStateException(
                    "Response projection disagrees with replacement result");
        }
    }

    private static boolean holdingSetsAgree(StoredPortfolio saved, CompositionResult result) {
        Map<String, BigDecimal> projected =
                saved.holdings().stream()
                        .collect(
                                Collectors.toMap(
                                        (StoredHolding h) -> h.state().ticker(),
                                        h -> h.state().quantity(),
                                        (a, b) -> a,
                                        HashMap::new));
        Map<String, BigDecimal> operation =
                result.holdings().stream()
                        .collect(
                                Collectors.toMap(
                                        DesiredHoldingState::ticker,
                                        DesiredHoldingState::quantity,
                                        (a, b) -> a,
                                        HashMap::new));
        if (projected.size() != operation.size()) {
            return false;
        }
        for (Map.Entry<String, BigDecimal> entry : operation.entrySet()) {
            BigDecimal projectedQty = projected.get(entry.getKey());
            if (projectedQty == null
                    || QuantityDomain.canonicalQuantity(projectedQty)
                                    .compareTo(QuantityDomain.canonicalQuantity(entry.getValue()))
                            != 0) {
                return false;
            }
        }
        return true;
    }
}
