package com.wealth.insight.adapter.in.messaging;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.math.BigDecimal;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;

import com.wealth.insight.application.port.in.RecordPriceUpdate;
import com.wealth.market.events.PriceUpdatedEvent;

class InsightEventListenerTest {

    private final RecordPriceUpdate recordPriceUpdate = mock(RecordPriceUpdate.class);
    private final InsightEventListener listener = new InsightEventListener(recordPriceUpdate);

    @Test
    void aValidEventIsRecorded() {
        var event = new PriceUpdatedEvent("AAPL", new BigDecimal("180.00"));

        listener.onPriceUpdated(event);

        verify(recordPriceUpdate).processUpdate(event);
    }

    @ParameterizedTest
    @NullSource
    @MethodSource("malformedEvents")
    void aMalformedEventIsRejected(PriceUpdatedEvent event) {
        assertThatExceptionOfType(MalformedEventException.class).isThrownBy(() -> listener.onPriceUpdated(event));

        verifyNoInteractions(recordPriceUpdate);
    }

    static Stream<PriceUpdatedEvent> malformedEvents() {
        return Stream.of(
                new PriceUpdatedEvent(null, new BigDecimal("180.00")),
                new PriceUpdatedEvent(" ", new BigDecimal("180.00")),
                new PriceUpdatedEvent("AAPL", null),
                new PriceUpdatedEvent("AAPL", BigDecimal.ZERO),
                new PriceUpdatedEvent("AAPL", new BigDecimal("-1")));
    }
}
