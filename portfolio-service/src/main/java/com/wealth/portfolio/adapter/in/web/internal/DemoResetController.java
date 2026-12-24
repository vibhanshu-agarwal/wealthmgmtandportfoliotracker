package com.wealth.portfolio.adapter.in.web.internal;

import com.wealth.portfolio.adapter.in.web.PortfolioResponse;
import com.wealth.portfolio.application.port.in.ResetDemoPortfolio;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal demo-reset endpoint. Protected by {@link com.wealth.portfolio.adapter.in.web.internal.InternalApiKeyFilter};
 * no caller-controlled user identity is accepted.
 */
@RestController
@RequestMapping("/api/internal/portfolio")
public class DemoResetController {

    private final ResetDemoPortfolio resetDemoPortfolio;

    public DemoResetController(ResetDemoPortfolio resetDemoPortfolio) {
        this.resetDemoPortfolio = resetDemoPortfolio;
    }

    @RequestMapping(value = "/demo-reset", method = {RequestMethod.POST, RequestMethod.PUT})
    public ResponseEntity<PortfolioResponse> demoReset(@Valid @RequestBody DemoResetRequest request) {
        return ResponseEntity.ok(
                PortfolioResponse.from(resetDemoPortfolio.reset(request.expectedVersion())));
    }
}
