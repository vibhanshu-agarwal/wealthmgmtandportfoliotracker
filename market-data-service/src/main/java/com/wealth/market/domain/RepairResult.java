package com.wealth.market.domain;

public record RepairResult(RepairOutcome outcome, long generation) {

    public int exitCode() {
        return outcome.exitCode();
    }
}
