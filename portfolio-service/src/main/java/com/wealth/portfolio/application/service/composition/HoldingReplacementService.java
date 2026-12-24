package com.wealth.portfolio.application.service.composition;

import com.wealth.portfolio.domain.composition.StoredPortfolio;
import com.wealth.portfolio.domain.composition.StoredHolding;
import com.wealth.portfolio.application.port.out.PortfolioStore;
import com.wealth.portfolio.domain.composition.CompositionResult;
import com.wealth.portfolio.domain.composition.DesiredHoldingState;
import com.wealth.portfolio.domain.composition.DuplicateTickerException;
import com.wealth.portfolio.domain.composition.HoldingSnapshot;
import com.wealth.portfolio.domain.composition.PortfolioVersionConflictException;
import com.wealth.portfolio.domain.composition.QuantityDomain;
import com.wealth.portfolio.domain.composition.QuantityOutOfDomainException;
import com.wealth.portfolio.domain.composition.RawIntent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Single versioned holdings writer (tasks 4.1 / 4.4). D2 order: version → semantic 400 →
 * catalog/lifecycle 422 → materialise → compare → parent CAS → child DML. The last two are
 * {@link PortfolioStore#replaceHoldings}, inside the transaction that starts here.
 */
@Service
public class HoldingReplacementService {

    private final PortfolioStore portfolioStore;
    private final CompositionCatalogValidator catalogValidator;

    public HoldingReplacementService(
            PortfolioStore portfolioStore, CompositionCatalogValidator catalogValidator) {
        this.portfolioStore = portfolioStore;
        this.catalogValidator = catalogValidator;
    }

    @Transactional
    @CacheEvict(value = "portfolio-analytics", key = "#userId")
    public CompositionResult replace(
            String userId, long expectedVersion, List<RawIntent> intent, TuplePreparer preparer) {
        List<RawIntent> safeIntent = intent == null ? List.of() : List.copyOf(intent);
        List<StoredPortfolio> existing = portfolioStore.findByUserId(userId);
        if (existing.isEmpty()) {
            return replaceAbsent(userId, expectedVersion, safeIntent, preparer);
        }
        return replacePresent(existing.getFirst(), expectedVersion, safeIntent, preparer);
    }

    private CompositionResult replaceAbsent(
            String userId, long expectedVersion, List<RawIntent> intent, TuplePreparer preparer) {
        if (expectedVersion != 0L) {
            throw new PortfolioVersionConflictException(0L);
        }
        validateSemantic(intent);
        catalogValidator.validate(intent, List.of());
        List<DesiredHoldingState> desired = preparer.materialise(intent, List.of());

        StoredPortfolio created = portfolioStore.create(userId);
        // Aggregate_Creation is never a no-op, even with an empty desired set.
        StoredPortfolio portfolio =
                portfolioStore.replaceHoldings(created.id(), /* expectedVersion */ 0L, desired);

        return toResult(portfolio, desired, /* created */ true, /* noOp */ false);
    }

    private CompositionResult replacePresent(
            StoredPortfolio portfolio,
            long expectedVersion,
            List<RawIntent> intent,
            TuplePreparer preparer) {
        List<HoldingSnapshot> locked =
                portfolio.holdings().stream().map(StoredHolding::state).toList();

        if (portfolio.version() != expectedVersion) {
            throw new PortfolioVersionConflictException(portfolio.version());
        }

        validateSemantic(intent);
        catalogValidator.validate(intent, locked);
        List<DesiredHoldingState> desired = preparer.materialise(intent, locked);

        if (tuplesEqual(desired, locked)) {
            // No-op responses expose the locked persisted representation, not the request's
            // uncanonicalised desired quantities (P7 / P11f).
            return toResult(
                    portfolio, desiredFromLocked(locked), /* created */ false, /* noOp */ true);
        }

        StoredPortfolio saved =
                portfolioStore.replaceHoldings(portfolio.id(), expectedVersion, desired);

        return toResult(saved, desired, /* created */ false, /* noOp */ false);
    }

    static void validateSemantic(List<RawIntent> intent) {
        List<String> quantityOffenders = new ArrayList<>();
        Set<String> seenQuantity = new LinkedHashSet<>();
        for (RawIntent item : intent) {
            if (!QuantityDomain.isValid(item.quantity()) && seenQuantity.add(item.ticker())) {
                quantityOffenders.add(item.ticker());
            }
        }
        if (!quantityOffenders.isEmpty()) {
            throw new QuantityOutOfDomainException(quantityOffenders);
        }

        Map<String, Integer> counts = new LinkedHashMap<>();
        for (RawIntent item : intent) {
            counts.merge(item.ticker(), 1, Integer::sum);
        }
        List<String> duplicates =
                counts.entrySet().stream()
                        .filter(e -> e.getValue() > 1)
                        .map(Map.Entry::getKey)
                        .toList();
        if (!duplicates.isEmpty()) {
            throw new DuplicateTickerException(duplicates);
        }
    }

    static boolean tuplesEqual(List<DesiredHoldingState> desired, List<HoldingSnapshot> locked) {
        if (desired.size() != locked.size()) {
            return false;
        }
        Map<String, HoldingSnapshot> byTicker =
                locked.stream()
                        .collect(Collectors.toMap(HoldingSnapshot::ticker, h -> h, (a, b) -> a));
        Set<String> seen = new HashSet<>();
        for (DesiredHoldingState d : desired) {
            if (!seen.add(d.ticker())) {
                return false;
            }
            HoldingSnapshot existing = byTicker.get(d.ticker());
            if (existing == null) {
                return false;
            }
            DesiredHoldingState asDesired =
                    new DesiredHoldingState(
                            existing.ticker(),
                            existing.quantity(),
                            existing.avgCostBasis(),
                            existing.costBasisCurrency(),
                            existing.costBasisSource(),
                            existing.costBasisAsOf());
            if (!d.samePersistedTuple(asDesired)) {
                return false;
            }
        }
        return true;
    }

    static List<DesiredHoldingState> desiredFromLocked(List<HoldingSnapshot> locked) {
        return locked.stream()
                .map(
                        h ->
                                new DesiredHoldingState(
                                        h.ticker(),
                                        h.quantity(),
                                        h.avgCostBasis(),
                                        h.costBasisCurrency(),
                                        h.costBasisSource(),
                                        h.costBasisAsOf()))
                .toList();
    }

    private static CompositionResult toResult(
            StoredPortfolio portfolio,
            List<DesiredHoldingState> holdings,
            boolean created,
            boolean noOp) {
        return new CompositionResult(
                portfolio.id(),
                portfolio.userId(),
                portfolio.createdAt(),
                portfolio.updatedAt(),
                portfolio.version(),
                holdings,
                created,
                noOp);
    }
}
