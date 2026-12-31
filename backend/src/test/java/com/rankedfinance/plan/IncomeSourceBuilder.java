package com.rankedfinance.plan;

import java.math.BigDecimal;
import java.util.UUID;

/** An income source for tests: a 2,000.00 biweekly salary unless a test says otherwise. */
final class IncomeSourceBuilder {

    private final UUID id = UUID.randomUUID();
    private String name = "Pay";
    private IncomeType type = IncomeType.SALARY;
    private PaySchedule schedule = PaySchedule.BIWEEKLY;
    private BigDecimal planned = new BigDecimal("2000.00");
    private BigDecimal extraShift;
    private UUID accountId;
    private String merchantKey;
    private boolean active = true;

    static IncomeSourceBuilder source() {
        return new IncomeSourceBuilder();
    }

    IncomeSourceBuilder name(String name) {
        this.name = name;
        return this;
    }

    IncomeSourceBuilder pays(IncomeType type, PaySchedule schedule, String planned) {
        this.type = type;
        this.schedule = schedule;
        this.planned = new BigDecimal(planned);
        return this;
    }

    IncomeSourceBuilder extraShift(String amount) {
        this.extraShift = new BigDecimal(amount);
        return this;
    }

    IncomeSourceBuilder matches(UUID accountId, String merchantKey) {
        this.accountId = accountId;
        this.merchantKey = merchantKey;
        return this;
    }

    IncomeSourceBuilder inactive() {
        this.active = false;
        return this;
    }

    IncomeSource build() {
        return new IncomeSource(id, details());
    }

    IncomeSource.Details details() {
        return new IncomeSource.Details(
                name,
                type,
                schedule,
                planned,
                null,
                null,
                extraShift,
                accountId,
                null,
                merchantKey,
                active);
    }
}
