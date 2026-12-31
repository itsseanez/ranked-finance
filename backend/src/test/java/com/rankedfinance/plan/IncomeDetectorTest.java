package com.rankedfinance.plan;

import static com.rankedfinance.plan.IncomeSourceBuilder.source;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class IncomeDetectorTest {

    static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final UUID JOINT = UUID.fromString("00000000-0000-0000-0000-000000000002");

    private static LocalDate day(String date) {
        return LocalDate.parse(date);
    }

    private static IncomeDeposit paid(UUID account, String date, String amount, String merchant) {
        return new IncomeDeposit(
                account,
                "Checking",
                day(date),
                new BigDecimal(amount),
                merchant,
                merchant + " DIRECT DEP",
                merchant.toUpperCase());
    }

    /** Deposits of 1,000.00 from Acme into Checking on these days. */
    private static List<IncomeDeposit> acme(String... dates) {
        List<IncomeDeposit> deposits = new ArrayList<>();
        for (String date : dates) {
            deposits.add(paid(CHECKING, date, "1000.00", "Acme"));
        }
        return deposits;
    }

    private static List<IncomeProposal> detect(List<IncomeDeposit> deposits) {
        return IncomeDetector.detect(deposits, List.of(), Set.of());
    }

    private static PaySchedule schedule(String... dates) {
        return detect(acme(dates)).getFirst().schedule();
    }

    @Test
    void aSteadyPaycheckIsASalaryAtItsMedian() {
        var proposals =
                detect(
                        List.of(
                                paid(CHECKING, "2026-11-20", "4600.00", "Acme"),
                                paid(CHECKING, "2026-12-04", "4610.00", "Acme"),
                                paid(CHECKING, "2026-12-18", "4600.00", "Acme")));

        assertThat(proposals).hasSize(1);
        IncomeProposal p = proposals.getFirst();
        assertThat(p.matchKey()).isEqualTo(CHECKING + ":ACME");
        assertThat(p.merchantKey()).isEqualTo("ACME");
        assertThat(p.suggestedName()).isEqualTo("Acme");
        assertThat(p.accountId()).isEqualTo(CHECKING);
        assertThat(p.accountName()).isEqualTo("Checking");
        assertThat(p.type()).isEqualTo(IncomeType.SALARY);
        assertThat(p.schedule()).isEqualTo(PaySchedule.BIWEEKLY);
        assertThat(p.suggestedPlannedAmount()).isEqualTo("4600.00");
        assertThat(p.averageAmount()).isEqualTo("4603.33");
        assertThat(p.rangeLow()).isEqualTo("4600.00");
        assertThat(p.rangeHigh()).isEqualTo("4610.00");
        assertThat(p.depositCount()).isEqualTo(3);
        assertThat(p.lastDepositDate()).isEqualTo(day("2026-12-18"));
    }

    @Test
    void payThatVariesIsHourlyAtItsLowerQuartile() {
        var p =
                detect(
                                List.of(
                                        paid(CHECKING, "2026-12-04", "520.00", "Bar"),
                                        paid(CHECKING, "2026-12-11", "980.00", "Bar"),
                                        paid(CHECKING, "2026-12-18", "750.00", "Bar"),
                                        paid(CHECKING, "2026-12-25", "640.00", "Bar"),
                                        paid(CHECKING, "2027-01-01", "860.00", "Bar")))
                        .getFirst();

        assertThat(p.type()).isEqualTo(IncomeType.HOURLY);
        assertThat(p.schedule()).isEqualTo(PaySchedule.WEEKLY);
        assertThat(p.suggestedPlannedAmount()).isEqualTo("640.00");
    }

    @Test
    void fivePercentApartIsStillFixedPay() {
        assertThat(
                        detect(
                                        List.of(
                                                paid(CHECKING, "2026-12-01", "1000.00", "A"),
                                                paid(CHECKING, "2026-12-08", "1000.00", "A"),
                                                paid(CHECKING, "2026-12-15", "1050.00", "A")))
                                .getFirst()
                                .type())
                .isEqualTo(IncomeType.SALARY);
        assertThat(
                        detect(
                                        List.of(
                                                paid(CHECKING, "2026-12-01", "1000.00", "A"),
                                                paid(CHECKING, "2026-12-08", "1000.00", "A"),
                                                paid(CHECKING, "2026-12-15", "1050.01", "A")))
                                .getFirst()
                                .type())
                .isEqualTo(IncomeType.HOURLY);
    }

    @Test
    void theMedianGapDecidesTheSchedule() {
        assertThat(schedule("2026-11-06", "2026-11-13", "2026-11-20"))
                .isEqualTo(PaySchedule.WEEKLY);
        // One late week doesn't change it.
        assertThat(schedule("2026-11-06", "2026-11-13", "2026-11-20", "2026-12-04"))
                .isEqualTo(PaySchedule.WEEKLY);
        assertThat(schedule("2026-10-09", "2026-10-23", "2026-11-06", "2026-11-20"))
                .isEqualTo(PaySchedule.BIWEEKLY);
        assertThat(schedule("2026-10-05", "2026-11-05", "2026-12-04"))
                .isEqualTo(PaySchedule.MONTHLY);
        assertThat(schedule("2026-11-01", "2026-11-04")).isEqualTo(PaySchedule.IRREGULAR);
        assertThat(schedule("2026-10-01", "2026-10-21")).isEqualTo(PaySchedule.IRREGULAR);
        assertThat(schedule("2026-09-15", "2026-12-15")).isEqualTo(PaySchedule.IRREGULAR);
    }

    @Test
    void payOnTheSameTwoDaysOfTheMonthIsSemimonthly() {
        // The 1st and 15th; Nov 1 and Nov 15 are Sundays, so those pay on the Friday before.
        assertThat(schedule("2026-10-01", "2026-10-15", "2026-10-30", "2026-11-13", "2026-12-01"))
                .isEqualTo(PaySchedule.SEMIMONTHLY);
        // The 15th and the last day of the month.
        assertThat(schedule("2026-10-15", "2026-10-31", "2026-11-15", "2026-11-30"))
                .isEqualTo(PaySchedule.SEMIMONTHLY);
        // 17 days apart fits only with the pattern.
        assertThat(schedule("2026-10-15", "2026-11-01")).isEqualTo(PaySchedule.SEMIMONTHLY);
        assertThat(schedule("2026-10-05", "2026-10-22")).isEqualTo(PaySchedule.IRREGULAR);
    }

    @Test
    void everySecondFridayNearTheSemimonthlyDaysIsStillBiweekly() {
        // Exactly 14 days apart: Oct 2, 16, and 30 are all near the 1st, 15th, or month's end.
        assertThat(schedule("2026-10-02", "2026-10-16", "2026-10-30"))
                .isEqualTo(PaySchedule.BIWEEKLY);
    }

    @Test
    void depositsOnOneDayAreOnePayday() {
        // Pay split into two deposits, or two people paid by one employer.
        var p =
                detect(
                                List.of(
                                        paid(CHECKING, "2026-12-04", "600.00", "Acme"),
                                        paid(CHECKING, "2026-12-04", "400.00", "Acme"),
                                        paid(CHECKING, "2026-12-18", "400.00", "Acme"),
                                        paid(CHECKING, "2026-12-18", "600.00", "Acme")))
                        .getFirst();

        assertThat(p.schedule()).isEqualTo(PaySchedule.BIWEEKLY);
        assertThat(p.type()).isEqualTo(IncomeType.SALARY);
        assertThat(p.suggestedPlannedAmount()).isEqualTo("1000.00");
        assertThat(p.depositCount()).isEqualTo(2);
    }

    @Test
    void onePaydayIsNotAPattern() {
        assertThat(detect(acme("2026-12-04"))).isEmpty();
        assertThat(detect(acme("2026-12-04", "2026-12-04"))).isEmpty();
        assertThat(detect(List.of())).isEmpty();
    }

    @Test
    void eachAccountIsItsOwnGroupNewestFirst() {
        List<IncomeDeposit> deposits = new ArrayList<>(acme("2026-11-06", "2026-11-20"));
        deposits.add(paid(JOINT, "2026-12-04", "1000.00", "Acme"));
        deposits.add(paid(JOINT, "2026-12-18", "1000.00", "Acme"));
        deposits.add(paid(JOINT, "2026-12-04", "2000.00", "Zeta"));
        deposits.add(paid(JOINT, "2026-12-18", "2000.00", "Zeta"));

        assertThat(detect(deposits))
                .extracting(IncomeProposal::matchKey)
                .containsExactly(JOINT + ":ZETA", JOINT + ":ACME", CHECKING + ":ACME");
        assertThat(detect(deposits.reversed())).isEqualTo(detect(deposits));
    }

    @Test
    void aMissingMerchantKeyFallsBackToTheDescription() {
        assertThat(
                        detect(
                                List.of(
                                        noKey("2026-12-04", "Payroll #1234 Acme"),
                                        noKey("2026-12-18", "Payroll #5678 Acme"))))
                .extracting(IncomeProposal::merchantKey)
                .containsExactly("PAYROLL ACME");
        // Nothing left once the numbers go: the description itself is the key.
        assertThat(detect(List.of(noKey("2026-12-04", "12345"), noKey("2026-12-18", "12345"))))
                .extracting(IncomeProposal::merchantKey)
                .containsExactly("12345");
        // Control characters in a fallback description are collapsed to spaces so the key stays
        // confirmable and dismissable.
        IncomeProposal cleaned =
                detect(
                                List.of(
                                        noKey("2026-12-04", "123\t456\r\n789"),
                                        noKey("2026-12-18", "123\t456\r\n789")))
                        .getFirst();
        assertThat(cleaned.merchantKey()).isEqualTo("123 456 789");
        assertThat(cleaned.matchKey()).isEqualTo(CHECKING + ":123 456 789");
        assertThat(cleaned.merchantKey().chars().anyMatch(Character::isISOControl)).isFalse();
        assertThat(cleaned.matchKey().chars().anyMatch(Character::isISOControl)).isFalse();
    }

    private static IncomeDeposit noKey(String date, String description) {
        return new IncomeDeposit(
                CHECKING,
                "Checking",
                day(date),
                new BigDecimal("1000.00"),
                null,
                description,
                null);
    }

    @Test
    void aLongDescriptionIsCutToWhatASourceCanStore() {
        String description = "ACME " + "PAYROLL ".repeat(30);
        IncomeProposal p =
                detect(List.of(noKey("2026-12-04", description), noKey("2026-12-18", description)))
                        .getFirst();

        assertThat(p.suggestedName()).hasSizeLessThanOrEqualTo(80).startsWith("ACME PAYROLL");
        assertThat(p.merchantKey()).hasSizeLessThanOrEqualTo(IncomeDetector.MAX_KEY_LENGTH);
        // Confirming it with the key it was given still matches it.
        assertThat(
                        IncomeDetector.detect(
                                List.of(
                                        noKey("2026-12-04", description),
                                        noKey("2026-12-18", description)),
                                List.of(source().matches(CHECKING, p.merchantKey()).build()),
                                Set.of()))
                .isEmpty();
    }

    @Test
    void whatASourceAlreadyCoversIsNotProposed() {
        List<IncomeDeposit> deposits = acme("2026-12-04", "2026-12-18");

        assertThat(covered(deposits, source().matches(CHECKING, "ACME"))).isEmpty();
        // With no account it covers every account.
        assertThat(covered(deposits, source().matches(null, "ACME"))).isEmpty();
        // A paused source still speaks for its deposits.
        assertThat(covered(deposits, source().matches(CHECKING, "ACME").inactive())).isEmpty();

        assertThat(covered(deposits, source().matches(JOINT, "ACME"))).hasSize(1);
        assertThat(covered(deposits, source().matches(CHECKING, "OTHER"))).hasSize(1);
        assertThat(covered(deposits, source().matches(CHECKING, null))).hasSize(1);
    }

    private static List<IncomeProposal> covered(
            List<IncomeDeposit> deposits, IncomeSourceBuilder source) {
        return IncomeDetector.detect(deposits, List.of(source.build()), Set.of());
    }

    @Test
    void aDismissedPatternIsNotProposed() {
        List<IncomeDeposit> deposits = acme("2026-12-04", "2026-12-18");

        assertThat(IncomeDetector.detect(deposits, List.of(), Set.of(CHECKING + ":ACME")))
                .isEmpty();
        assertThat(IncomeDetector.detect(deposits, List.of(), Set.of(JOINT + ":ACME"))).hasSize(1);
    }
}
