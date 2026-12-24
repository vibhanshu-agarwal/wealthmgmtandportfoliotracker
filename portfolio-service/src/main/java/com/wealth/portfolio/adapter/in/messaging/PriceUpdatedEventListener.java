package com.wealth.portfolio.adapter.in.messaging;

import com.wealth.portfolio.application.port.in.ProjectPrice;

import com.wealth.market.events.PriceUpdatedEvent;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Kafka consumer boundary for market price updates.
 *
 * <p>The listener validates the incoming event before delegating to
 * {@link ProjectPrice}. Invalid events throw {@link MalformedEventException},
 * which is registered as non-retryable and routes directly to {@code market-prices.DLT}.
 */
@Service
public class PriceUpdatedEventListener {

    private static final Logger log = LoggerFactory.getLogger(PriceUpdatedEventListener.class);
    private static final int LOGGED_CHARACTERS = 500;

    private final ProjectPrice projectPrice;

    public PriceUpdatedEventListener(ProjectPrice projectPrice) {
        this.projectPrice = projectPrice;
    }

    @KafkaListener(
            topics = "market-prices",
            groupId = "portfolio-group",
            containerFactory = "priceUpdatedKafkaListenerContainerFactory"
    )
    public void on(PriceUpdatedEvent event) {
        if (event == null) {
            throw new MalformedEventException("PriceUpdatedEvent must not be null");
        }
        if (event.ticker() == null || event.ticker().isBlank()) {
            throw new MalformedEventException(
                    "PriceUpdatedEvent.ticker must not be null or blank, got: " + event.ticker());
        }
        if (event.newPrice() == null) {
            throw new MalformedEventException(
                    "PriceUpdatedEvent.newPrice must not be null for ticker: " + event.ticker());
        }
        if (event.newPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new MalformedEventException(
                    "PriceUpdatedEvent.newPrice must be positive, got: " + event.newPrice()
                    + " for ticker: " + event.ticker());
        }

        log.info("Kafka: Price update received: {} @ {}", event.ticker(), event.newPrice());
        projectPrice.upsertLatestPrice(event);
    }

    @KafkaListener(
            topics = "market-prices.DLT",
            groupId = "portfolio-group-dlt",
            containerFactory = "deadLetterKafkaListenerContainerFactory"
    )
    void onDlt(ConsumerRecord<byte[], byte[]> failed) {
        byte[] partition = header(failed, KafkaHeaders.DLT_ORIGINAL_PARTITION);
        byte[] offset = header(failed, KafkaHeaders.DLT_ORIGINAL_OFFSET);
        log.error(
                "DLT: Failed record received — offset={} from={}-{}@{} error={} message={} payload={}",
                failed.offset(),
                printable(header(failed, KafkaHeaders.DLT_ORIGINAL_TOPIC)),
                partition == null ? null : ByteBuffer.wrap(partition).getInt(),
                offset == null ? null : ByteBuffer.wrap(offset).getLong(),
                printable(header(failed, KafkaHeaders.DLT_EXCEPTION_CAUSE_FQCN)),
                printable(header(failed, KafkaHeaders.DLT_EXCEPTION_MESSAGE)),
                printable(failed.value())
        );
    }

    private static byte[] header(ConsumerRecord<?, ?> failed, String name) {
        var header = failed.headers().lastHeader(name);
        return header == null ? null : header.value();
    }

    /** The first characters on one line, so that a record cannot forge log lines. */
    private static String printable(byte[] text) {
        if (text == null) {
            return null;
        }
        String decoded = new String(text, StandardCharsets.UTF_8);
        return decoded.substring(0, Math.min(decoded.length(), LOGGED_CHARACTERS))
                .replaceAll("[\\p{C}\\p{Zl}\\p{Zp}]", " ");
    }
}
