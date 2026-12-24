package com.wealth.market.adapter.in.web;

import com.wealth.market.application.port.in.GetPrices;
import com.wealth.market.domain.PriceChange;
import com.wealth.market.domain.AssetPrice;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Read-only REST adapter for stored market prices.
 *
 * <p>There is deliberately no public write here. The former {@code POST /prices/{ticker}} let any
 * ordinary signed-in account overwrite shared prices and publish events. Prices are written by
 * the refresh Job, local seeding and the internal seed, which requires the internal API key.
 * {@code MarketPriceWriteRemovalIT} pins the absence of a write under {@code /api/market}.
 *
 * <h2>Wave 2 changes</h2>
 * <ul>
 *   <li>Response DTO now carries {@code quoteCurrency}, {@code observedAt}, reference price,
 *       and nullable {@code changeAbsolute}/{@code changePercent}/{@code changeBasis}.</li>
 *   <li>Filtered path: the silent {@code .limit(25)} truncation is replaced. If the caller
 *       requests more tickers than {@link #MAX_TICKERS_PER_REQUEST}, a {@code 400} is returned
 *       rather than silently dropping the excess. Tickers not found in the data store are
 *       included in the response as explicit "unavailable" rows (null price) rather than
 *       omitted.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/market")
public class MarketPriceController {

    private static final Logger log = LoggerFactory.getLogger(MarketPriceController.class);

    /**
     * Maximum tickers accepted in a single filtered request.
     * The golden-state portfolio holds 160 tickers; this cap is intentionally set above that
     * so a single request can cover the full portfolio. It stays below 250 to avoid payload
     * bloat under Lambda / Function URL 6 MB limits (~100 bytes × 250 = 25 KB, well within).
     */
    static final int MAX_TICKERS_PER_REQUEST = 200;

    /**
     * Hard cap on the no-filter (return-all) path.
     */
    static final int MAX_UNFILTERED_RESULTS = 100;

    private final GetPrices getPrices;

    public MarketPriceController(GetPrices getPrices) {
        this.getPrices = getPrices;
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of("status", "UP", "service", "market-data-service"));
    }

    @GetMapping("/prices")
    public ResponseEntity<?> getPrices(
            @RequestParam(required = false) String tickers
    ) {
        if (tickers == null || tickers.isBlank()) {
            // No filter — return all known prices up to the hard cap.
            var prices = getPrices.all();
            if (prices.size() > MAX_UNFILTERED_RESULTS) {
                log.warn("getPrices: unfiltered result set ({}) exceeds cap ({}); truncating",
                        prices.size(), MAX_UNFILTERED_RESULTS);
            }
            List<MarketPriceDto> response = prices.stream()
                    .limit(MAX_UNFILTERED_RESULTS)
                    .map(this::toDto)
                    .toList();
            return ResponseEntity.ok(response);
        }

        List<String> tickerList = Arrays.stream(tickers.split(","))
                .map(String::trim)
                .filter(s -> !s.isBlank())
                .distinct()
                .toList();

        // Reject over-limit requests explicitly rather than silently dropping tickers.
        if (tickerList.size() > MAX_TICKERS_PER_REQUEST) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "Too many tickers requested",
                    "requested", tickerList.size(),
                    "limit", MAX_TICKERS_PER_REQUEST
            ));
        }

        // Fetch found tickers from the data store.
        Map<String, AssetPrice> found = getPrices.byTickers(tickerList)
                .stream()
                .collect(Collectors.toMap(AssetPrice::getTicker, p -> p));

        // Build a response entry for every requested ticker — missing ones become
        // explicit "unavailable" rows rather than being omitted (Req 1 AC1, AC3).
        Set<String> requested = Set.copyOf(tickerList);
        List<MarketPriceDto> response = tickerList.stream()
                .map(ticker -> {
                    AssetPrice price = found.get(ticker);
                    if (price == null) {
                        log.debug("getPrices: ticker {} not found in data store — returning unavailable row", ticker);
                        return MarketPriceDto.unavailable(ticker);
                    }
                    return toDto(price);
                })
                .toList();

        return ResponseEntity.ok(response);
    }

    // ── Mapping helper ────────────────────────────────────────────────────────

    private MarketPriceDto toDto(AssetPrice price) {
        PriceChange change = PriceChange.of(price, Instant.now());
        return MarketPriceDto.fromAssetPrice(price, change.absolute(), change.percent(), change.basis());
    }
}
