package com.wealth.portfolio.domain.composition;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A portfolio and its holdings as they are saved. A plain copy: changing it saves nothing. */
public record StoredPortfolio(
        UUID id,
        String userId,
        Instant createdAt,
        Instant updatedAt,
        long version,
        List<StoredHolding> holdings) {}
