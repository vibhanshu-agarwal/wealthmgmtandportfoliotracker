package com.wealth.portfolio.domain.composition;

import java.math.BigDecimal;

/** Wire-level composition element before materialisation: canonical ticker + quantity only. */
public record RawIntent(String ticker, BigDecimal quantity) {}
