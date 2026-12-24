package com.wealth.portfolio.application.service;

import com.wealth.portfolio.domain.composition.StoredPortfolio;
import com.wealth.portfolio.application.port.out.ValuationStore;
import com.wealth.portfolio.application.port.out.PortfolioStore;
import com.wealth.portfolio.application.port.in.PortfolioSummary;
import com.wealth.portfolio.application.port.in.GetPortfolioVersion;
import com.wealth.portfolio.application.port.in.GetPortfolioSummary;
import com.wealth.portfolio.application.port.in.GetPortfolios;
import com.wealth.portfolio.application.AssetPriceFreshnessProperties;
import com.wealth.portfolio.application.FxProperties;
import com.wealth.portfolio.application.port.out.FxRateProvider;
import com.wealth.portfolio.application.port.out.HoldingValuationRow;
import com.wealth.portfolio.domain.AssetPriceFreshness;
import com.wealth.portfolio.domain.ExchangeRates;
import com.wealth.portfolio.domain.FreshnessState;
import com.wealth.portfolio.domain.FxRateUnavailableException;
import com.wealth.portfolio.domain.UserNotFoundException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;


@Service
public class PortfolioService
    implements GetPortfolios, GetPortfolioSummary, GetPortfolioVersion {

  private static final Logger log = LoggerFactory.getLogger(PortfolioService.class);

  private final PortfolioStore portfolioStore;
  private final ValuationStore valuationStore;
  private final FxRateProvider fxRateProvider;
  private final FxProperties fxProperties;
  private final AssetPriceFreshnessProperties freshnessProperties;
  private final TransactionTemplate readOnlyTransaction;

  public PortfolioService(
      PortfolioStore portfolioStore,
      ValuationStore valuationStore,
      FxRateProvider fxRateProvider,
      FxProperties fxProperties,
      AssetPriceFreshnessProperties freshnessProperties,
      PlatformTransactionManager transactionManager) {
    this.portfolioStore = portfolioStore;
    this.valuationStore = valuationStore;
    this.fxRateProvider = fxRateProvider;
    this.fxProperties = fxProperties;
    this.freshnessProperties = freshnessProperties;
    this.readOnlyTransaction = new TransactionTemplate(transactionManager);
    this.readOnlyTransaction.setReadOnly(true);
  }

  // Task 1.3 verified: @Transactional(readOnly = true) keeps the JPA session open while the
  // store reads the holdings of each portfolio.
  @Override
  @Transactional(readOnly = true)
  public List<StoredPortfolio> getByUserId(String userId) {
    requireUserExists(userId);
    return portfolioStore.findByUserId(userId);
  }

  @Override
  public long byUserId(String userId) {
    return portfolioStore.findVersionByUserId(userId).orElse(0L);
  }

  @Override
  public long byPortfolioId(UUID portfolioId) {
    return portfolioStore.findVersionById(portfolioId).orElse(0L);
  }

  @Override
  public PortfolioSummary getSummary(String userId) {
    // Before the transaction: a slow rate service must not keep a database connection busy.
    ExchangeRates rates = fxRateProvider.current();
    return readOnlyTransaction.execute(status -> summary(userId, rates));
  }

  private PortfolioSummary summary(String userId, ExchangeRates rates) {
    requireUserExists(userId);

    String baseCurrency = fxProperties.baseCurrency();

    // Fetch per-row holding data including each asset's quote currency
    List<HoldingValuationRow> rows = valuationStore.holdingRows(userId);

    Duration threshold = freshnessProperties.threshold();
    Instant now = Instant.now();
    FreshnessState overall = FreshnessState.FRESH;
    int staleHoldings = 0;
    int unknownPriceHoldings = 0;
    int missingPriceHoldings = 0;
    Instant oldestKnown = null;

    BigDecimal totalValue = BigDecimal.ZERO;
    boolean partialValuation = false;
    for (HoldingValuationRow row : rows) {
      FreshnessState holdingState =
          AssetPriceFreshness.evaluate(row.priceRowPresent(), row.observedAt(), threshold, now);
      overall = FreshnessState.mostSevere(overall, holdingState);
      switch (holdingState) {
        case STALE -> staleHoldings++;
        case UNKNOWN -> unknownPriceHoldings++;
        case MISSING -> missingPriceHoldings++;
        case FRESH -> {
          // counted via overall reduction
        }
      }
      if (row.priceRowPresent() && row.observedAt() != null) {
        if (oldestKnown == null || row.observedAt().isBefore(oldestKnown)) {
          oldestKnown = row.observedAt();
        }
      }

      if (!row.priceRowPresent()) {
        partialValuation = true;
        continue;
      }

      BigDecimal rate;
      try {
        rate = rates.rate(row.quoteCurrency(), baseCurrency);
      } catch (FxRateUnavailableException e) {
        log.debug("FX rate unavailable for {} → {} — holding {} excluded from total",
            row.quoteCurrency(), baseCurrency, row.assetTicker());
        partialValuation = true;
        continue;
      }

      BigDecimal holdingValue =
          row.quantity()
              .multiply(row.currentPrice())
              .multiply(rate)
              .setScale(4, RoundingMode.HALF_UP);

      totalValue = totalValue.add(holdingValue);
    }

    var portfolios = portfolioStore.findByUserId(userId);
    int totalHoldings = portfolios.stream().mapToInt(p -> p.holdings().size()).sum();

    return new PortfolioSummary(
        userId,
        portfolios.size(),
        totalHoldings,
        totalValue,
        baseCurrency,
        partialValuation,
        new PortfolioSummary.Freshness(
            overall,
            oldestKnown,
            staleHoldings,
            unknownPriceHoldings,
            missingPriceHoldings));
  }

  private void requireUserExists(String userId) {
    // portfolios.user_id is a plain VARCHAR that stores the JWT subclaim (e.g. "user-001").
    // The users table uses UUID PKs, but the portfolio service does not require a UUID-format
    // userId — the API Gateway has already authenticated the request via JWT validation.
    // We skip the UUID-parse guard and simply verify the user_id has at least one portfolio
    // row, which is sufficient to confirm the caller is a known user.
    // If the userId has no portfolios, getByUserId returns an empty list (not a 404).
    // The 404 path is preserved only for explicit user-not-found semantics via email lookup.
    boolean exists = portfolioStore.existsByUserId(userId);
    if (!exists) {
      // Check if there is a user record with this id as a UUID (legacy UUID-format sub claims)
      try {
        UUID uuid = UUID.fromString(userId);
        if (!portfolioStore.userExists(uuid)) {
          throw new UserNotFoundException(userId);
        }
      } catch (IllegalArgumentException ex) {
        // Non-UUID sub claim (e.g. "user-001") — trust the gateway authentication.
        // The user is authenticated; they simply have no portfolios yet.
        log.debug("UserId '{}' is not a valid UUID format: {}", userId, ex.getMessage());
      }
    }
  }
}
