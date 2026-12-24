package com.wealth.portfolio.adapter.in.web.composition;

import java.util.List;
import com.wealth.portfolio.domain.composition.RawIntent;
import com.wealth.portfolio.application.port.in.ReplaceHoldings;
import com.wealth.portfolio.adapter.in.web.PortfolioResponse;

import static com.wealth.portfolio.domain.PortfolioConstants.X_USER_ID_HEADER;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public composition write boundary. Target portfolio is resolved from the gateway-injected
 * {@code X-User-Id}; no portfolio identifier is accepted on the wire.
 */
@RestController
@RequestMapping("/api/portfolio")
public class CompositionController {

    private final ReplaceHoldings replaceHoldings;

    public CompositionController(ReplaceHoldings replaceHoldings) {
        this.replaceHoldings = replaceHoldings;
    }

    @PutMapping("/holdings")
    public ResponseEntity<PortfolioResponse> replaceHoldings(
            @RequestHeader(X_USER_ID_HEADER) String userId,
            @Valid @RequestBody CompositionHoldingsRequest request) {
        List<RawIntent> intents =
                request.holdings().stream()
                        .map(h -> new RawIntent(h.ticker(), h.quantity()))
                        .toList();
        ReplaceHoldings.Outcome outcome =
                replaceHoldings.replace(userId, request.expectedVersion(), intents);
        PortfolioResponse response = PortfolioResponse.from(outcome.portfolio());
        if (outcome.created()) {
            return ResponseEntity.status(HttpStatus.CREATED).body(response);
        }
        return ResponseEntity.ok(response);
    }
}
