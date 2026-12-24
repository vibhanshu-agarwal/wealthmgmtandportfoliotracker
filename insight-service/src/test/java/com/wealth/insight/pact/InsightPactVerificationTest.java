package com.wealth.insight.pact;

import au.com.dius.pact.provider.junit5.PactVerificationContext;
import au.com.dius.pact.provider.junitsupport.Provider;
import au.com.dius.pact.provider.junitsupport.State;
import au.com.dius.pact.provider.junitsupport.loader.PactFolder;
import au.com.dius.pact.provider.spring.spring7.Spring7MockMvcTestTarget;
import com.wealth.catalog.SupportedCatalog;
import com.wealth.insight.application.service.TickerCatalogService;
import com.wealth.insight.application.port.out.AiInsightService;
import com.wealth.insight.adapter.in.web.GlobalExceptionHandler;
import com.wealth.insight.adapter.in.web.InsightController;
import com.wealth.insight.application.service.MarketDataService;
import com.wealth.insight.domain.TickerSummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.when;

/**
 * Pact provider verification test for insight-service.
 *
 * <p>Replays consumer contracts from {@code frontend/pacts/} against the
 * {@link InsightController} using a standalone MockMvc setup — no full
 * application context required.
 */
@ExtendWith(MockitoExtension.class)
@Provider("insight-service")
@PactFolder("../frontend/pacts")
class InsightPactVerificationTest {

    @Mock
    private MarketDataService marketDataService;

    @Mock
    private AiInsightService aiInsightService;

    /** The real catalog: the controller reads each summary's quote currency from it. */
    @Spy
    private TickerCatalogService catalog = new TickerCatalogService(SupportedCatalog.load());

    @InjectMocks
    private InsightController insightController;

    @BeforeEach
    void setUp(PactVerificationContext context) {
        Spring7MockMvcTestTarget testTarget = new Spring7MockMvcTestTarget();
        testTarget.setControllers(insightController);
        testTarget.setControllerAdvices(new GlobalExceptionHandler());
        context.setTarget(testTarget);
    }

    @TestTemplate
    @ExtendWith(au.com.dius.pact.provider.spring.spring7.PactVerificationSpring7Provider.class)
    void pactVerificationTestTemplate(PactVerificationContext context) {
        context.verifyInteraction();
    }

    @State("market summary data is available")
    void marketSummaryDataIsAvailable() {
        TickerSummary aaplSummary = new TickerSummary(
                "AAPL",
                new BigDecimal("178.50"),
                List.of(new BigDecimal("175.00")),
                new BigDecimal("2.00"),
                null
        );

        Map<String, TickerSummary> summaries = new LinkedHashMap<>();
        summaries.put("AAPL", aaplSummary);

        // The list endpoint no longer calls aiInsightService — no stub needed.
        when(marketDataService.getMarketSummary()).thenReturn(summaries);
    }
}
