package com.wealth.portfolio.application.service.composition;

import com.wealth.portfolio.domain.composition.StoredPortfolio;
import com.wealth.portfolio.domain.composition.StoredHolding;
import com.wealth.portfolio.domain.composition.HoldingSnapshot;
import com.wealth.portfolio.application.port.out.PortfolioStore;
import com.wealth.portfolio.application.port.in.ReplaceHoldings;
import com.wealth.portfolio.domain.composition.CompositionResult;
import com.wealth.portfolio.domain.composition.DesiredHoldingState;
import com.wealth.portfolio.domain.composition.PortfolioVersionConflictException;
import com.wealth.portfolio.domain.composition.RawIntent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CompositionWriteServiceTest {

    private static final String USER_ID = "00000000-0000-0000-0000-000000000001";
    private static final Instant CREATED = Instant.parse("2026-08-01T00:00:00Z");
    private static final Instant UPDATED = Instant.parse("2026-08-02T00:00:00Z");
    private static final Instant BASIS_AS_OF = Instant.parse("2026-07-01T00:00:00Z");

    @Mock private HoldingReplacementService replacementService;
    @Mock private CompositionTuplePreparer compositionTuplePreparer;
    @Mock private PortfolioStore portfolioStore;

    private CompositionWriteService service;

    @BeforeEach
    void setUp() {
        service =
                new CompositionWriteService(
                        replacementService,
                        compositionTuplePreparer,
                        portfolioStore);
    }

    @Test
    void replace_delegatesOnceWithTheIntentsAndInjectedPreparer() {
        UUID portfolioId = UUID.randomUUID();
        UUID holdingId = UUID.randomUUID();
        List<RawIntent> intents =
                List.of(
                        new RawIntent("AAPL", new BigDecimal("0.75000000")),
                        new RawIntent("MSFT", new BigDecimal("2.00000000")));

        CompositionResult result =
                new CompositionResult(
                        portfolioId,
                        USER_ID,
                        CREATED,
                        UPDATED,
                        8L,
                        List.of(
                                desired("AAPL", "0.75000000"),
                                desired("MSFT", "2.00000000")),
                        false,
                        false);
        StoredPortfolio mapped =
                new StoredPortfolio(
                        portfolioId,
                        USER_ID,
                        CREATED,
                        UPDATED,
                        8L,
                        List.of(
                                new StoredHolding(holdingId, snapshot("AAPL", new BigDecimal("0.75000000"))),
                                new StoredHolding(UUID.randomUUID(), snapshot("MSFT", new BigDecimal("2.00000000")))));

        when(replacementService.replace(
                        eq(USER_ID), eq(7L), anyList(), same(compositionTuplePreparer)))
                .thenReturn(result);
        when(portfolioStore.findById(portfolioId)).thenReturn(Optional.of(mapped));

        ReplaceHoldings.Outcome outcome = service.replace(USER_ID, 7L, intents);

        assertThat(outcome.created()).isFalse();
        assertThat(outcome.portfolio()).isSameAs(mapped);
        assertThat(outcome.portfolio().holdings()).allSatisfy(h -> assertThat(h.id()).isNotNull());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<RawIntent>> intentsCaptor = ArgumentCaptor.forClass(List.class);
        verify(replacementService)
                .replace(
                        eq(USER_ID),
                        eq(7L),
                        intentsCaptor.capture(),
                        same(compositionTuplePreparer));
        assertThat(intentsCaptor.getValue())
                .containsExactly(
                        new RawIntent("AAPL", new BigDecimal("0.75000000")),
                        new RawIntent("MSFT", new BigDecimal("2.00000000")));

        InOrder order = inOrder(replacementService, portfolioStore);
        order.verify(replacementService)
                .replace(eq(USER_ID), eq(7L), anyList(), same(compositionTuplePreparer));
        order.verify(portfolioStore).findById(portfolioId);
        verify(portfolioStore, never()).findByUserId(any());
    }

    @Test
    void replace_createdFlagComesFromReplacementOutcome() {
        UUID portfolioId = UUID.randomUUID();
        CompositionResult result =
                new CompositionResult(
                        portfolioId, USER_ID, CREATED, UPDATED, 1L, List.of(), true, false);
        StoredPortfolio mapped =
                new StoredPortfolio(portfolioId, USER_ID, CREATED, UPDATED, 1L, List.of());

        when(replacementService.replace(
                        eq(USER_ID), eq(0L), anyList(), same(compositionTuplePreparer)))
                .thenReturn(result);
        when(portfolioStore.findById(portfolioId)).thenReturn(Optional.of(mapped));

        ReplaceHoldings.Outcome outcome =
                service.replace(USER_ID, 0L, List.of());

        assertThat(outcome.created()).isTrue();
        assertThat(outcome.portfolio()).isSameAs(mapped);
    }

    @Test
    void replace_rejectsProjectionMismatchWithoutRepair() {
        UUID portfolioId = UUID.randomUUID();
        CompositionResult result =
                new CompositionResult(
                        portfolioId,
                        USER_ID,
                        CREATED,
                        UPDATED,
                        8L,
                        List.of(desired("AAPL", "0.75000000")),
                        false,
                        false);
        StoredPortfolio mismatched =
                new StoredPortfolio(
                        portfolioId,
                        USER_ID,
                        CREATED,
                        UPDATED,
                        9L,
                        List.of(
                                new StoredHolding(UUID.randomUUID(), snapshot("AAPL", new BigDecimal("0.75000000")))));

        when(replacementService.replace(
                        eq(USER_ID), eq(7L), anyList(), same(compositionTuplePreparer)))
                .thenReturn(result);
        when(portfolioStore.findById(portfolioId)).thenReturn(Optional.of(mismatched));

        assertThatThrownBy(
                        () ->
                                service.replace(
                                        USER_ID,
                                        7L,
                                        List.of(new RawIntent("AAPL", new BigDecimal("0.75000000")))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("disagrees");
    }

    @Test
    void replace_propagatesConflictWithoutProjectionLookupOrRetry() {
        when(replacementService.replace(
                        eq(USER_ID), anyLong(), anyList(), same(compositionTuplePreparer)))
                .thenThrow(new PortfolioVersionConflictException(4L));

        assertThatThrownBy(
                        () ->
                                service.replace(USER_ID, 3L, List.of()))
                .isInstanceOf(PortfolioVersionConflictException.class);

        verify(replacementService)
                .replace(eq(USER_ID), eq(3L), anyList(), same(compositionTuplePreparer));
        verify(portfolioStore, never()).findById(any());
    }

    private static DesiredHoldingState desired(String ticker, String quantity) {
        return new DesiredHoldingState(
                ticker,
                new BigDecimal(quantity),
                BigDecimal.ONE,
                "USD",
                "LIVE",
                BASIS_AS_OF);
    }

    private static HoldingSnapshot snapshot(String ticker, BigDecimal quantity) {
        return new HoldingSnapshot(ticker, quantity, null, null, null, null);
    }
}
