package com.wealth.portfolio.adapter.in.web;

import com.wealth.portfolio.domain.composition.StoredPortfolio;

import com.wealth.portfolio.adapter.in.web.composition.ToPlainStringSerializer;
import tools.jackson.databind.annotation.JsonSerialize;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Read-only projection returned by the Portfolio REST API.
 *
 * <p>This record is the only type that crosses the HTTP boundary — domain records are
 * never serialised directly, keeping the API contract decoupled from the persistence model.
 *
 * @param id        portfolio identifier
 * @param userId    owner identifier (plain string — no JPA association to the user module)
 * @param createdAt when the portfolio was created
 * @param updatedAt when the portfolio was last updated, serialized as the same ISO-8601
 *                  representation as {@code createdAt}
 * @param version   persisted Portfolio_Version
 * @param holdings  the asset holdings at the time of the request
 */
public record PortfolioResponse(
        UUID id,
        String userId,
        Instant createdAt,
        Instant updatedAt,
        long version,
        List<HoldingResponse> holdings
) {

    public static PortfolioResponse from(StoredPortfolio portfolio) {
        return new PortfolioResponse(
                portfolio.id(),
                portfolio.userId(),
                portfolio.createdAt(),
                portfolio.updatedAt(),
                portfolio.version(),
                portfolio.holdings().stream()
                        .map(h -> new HoldingResponse(h.id(), h.state().ticker(), h.state().quantity()))
                        .toList());
    }

    /**
     * A single asset holding within the portfolio.
     *
     * @param id          holding identifier
     * @param assetTicker the asset ticker symbol (e.g. "AAPL", "BTC")
     * @param quantity    the number of units held
     */
    public record HoldingResponse(
            UUID id,
            String assetTicker,
            @JsonSerialize(using = ToPlainStringSerializer.class)
            BigDecimal quantity
    ) {}
}
