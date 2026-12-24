package com.wealth.portfolio.domain.composition;

import java.util.UUID;

/** One saved holding. */
public record StoredHolding(UUID id, HoldingSnapshot state) {}
