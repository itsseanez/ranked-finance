package com.rankedfinance.peers;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.categories.CategoryKind;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The household's monthly spending per comparison group (spec, Spending). */
class PeerSpendingTest {

    private static final YearMonth LAST = YearMonth.of(2026, 10);
    private static final Set<String> ALL_ITEMS = PeerSpending.GROUPS.keySet();

    private final Map<YearMonth, List<MonthTotal>> totals = new HashMap<>();

    private void spend(YearMonth month, String key, String amount) {
        totals.computeIfAbsent(month, m -> new ArrayList<>())
                .add(new MonthTotal(key, CategoryKind.SPENDING, new BigDecimal(amount)));
    }

    private List<YearMonth> months(int count) {
        return PeerMonths.window(LAST.minusMonths(count), LAST);
    }

    private PeerSpending.Household household(int count, Set<String> peerItems) {
        return PeerSpending.household(totals, months(count), peerItems);
    }

    @Test
    void restaurantsAndCoffeeMakeEatingOut() {
        for (YearMonth m : months(12)) {
            spend(m, "food.restaurants", "-60.00");
            spend(m, "food.coffee", "-30.00");
        }

        var result = household(12, ALL_ITEMS);

        assertThat(result.monthlyByGroup().get("eating_out")).isEqualByComparingTo("90.00");
        assertThat(result.months()).isEqualTo(12);
    }

    @Test
    void averagesOverWindowMonths() {
        List<YearMonth> window = months(6);
        spend(window.get(0), "food.groceries", "-600.00");

        var result = household(6, ALL_ITEMS);

        assertThat(result.monthlyByGroup().get("groceries")).isEqualByComparingTo("100.00");
    }

    @Test
    void rentComparedOnlyWhenHouseholdPaysRent() {
        spend(months(6).getFirst(), "food.groceries", "-60.00");

        var none = household(6, ALL_ITEMS);
        assertThat(none.monthlyByGroup()).doesNotContainKey("rent");
        assertThat(none.notComparedCategories()).isEmpty();

        spend(months(6).getFirst(), "housing.rent", "-1200.00");

        var paid = household(6, ALL_ITEMS);
        assertThat(paid.monthlyByGroup().get("rent")).isEqualByComparingTo("200.00");

        // Rent paid but no renter average from the survey: not compared, never dropped.
        var noPeerRent = household(6, Set.of("groceries"));
        assertThat(noPeerRent.monthlyByGroup()).doesNotContainKey("rent");
        assertThat(noPeerRent.notComparedCategories()).containsExactly("housing.rent");
        assertThat(noPeerRent.notComparedMonthly()).isEqualByComparingTo("200.00");
    }

    @Test
    void netRefundGroupShowsZero() {
        List<YearMonth> window = months(3);
        spend(window.get(0), "shopping.clothing", "20.00");
        spend(window.get(1), "shopping.clothing", "-10.00");

        var result = household(3, ALL_ITEMS);

        assertThat(result.monthlyByGroup().get("clothing")).isEqualByComparingTo("0.00");
    }

    @Test
    void unmappedCategoryIsNotCompared() {
        YearMonth only = months(3).getFirst();
        spend(only, "housing.mortgage", "-1500.00");
        spend(only, "custom.boat", "-40.00");

        var result = PeerSpending.household(totals, List.of(only), ALL_ITEMS);

        assertThat(result.notComparedMonthly()).isEqualByComparingTo("1540.00");
        assertThat(result.notComparedCategories())
                .containsExactly("housing.mortgage", "custom.boat");
    }

    @Test
    void groupWithoutPeerRowMovesToNotCompared() {
        YearMonth only = months(3).getFirst();
        spend(only, "transport.gas", "-80.00");
        spend(only, "food.groceries", "-50.00");

        var result = PeerSpending.household(totals, List.of(only), Set.of("groceries"));

        assertThat(result.monthlyByGroup()).containsOnlyKeys("groceries");
        assertThat(result.notComparedCategories()).containsExactly("transport.gas");
        assertThat(result.notComparedMonthly()).isEqualByComparingTo("80.00");
    }

    @Test
    void healthInsuranceIsNotCompared() {
        YearMonth only = months(3).getFirst();
        spend(only, "insurance.health", "-300.00");
        spend(only, "insurance.auto", "-100.00");

        var result = PeerSpending.household(totals, List.of(only), ALL_ITEMS);

        assertThat(result.monthlyByGroup().get("car_home_insurance"))
                .isEqualByComparingTo("100.00");
        assertThat(result.notComparedCategories()).containsExactly("insurance.health");
    }

    // The CE health figure is medical services only, so pharmacy spending isn't compared.
    @Test
    void pharmacyIsNotCompared() {
        YearMonth only = months(3).getFirst();
        spend(only, "health.pharmacy", "-45.00");
        spend(only, "health.medical", "-120.00");
        spend(only, "health.dental_vision", "-30.00");

        var result = PeerSpending.household(totals, List.of(only), ALL_ITEMS);

        assertThat(result.monthlyByGroup().get("health_care")).isEqualByComparingTo("150.00");
        assertThat(result.notComparedCategories()).containsExactly("health.pharmacy");
        assertThat(result.notComparedMonthly()).isEqualByComparingTo("45.00");
    }

    @Test
    void comparedTotalUsesBothSidesOnly() {
        var mine = Map.of("groceries", new BigDecimal("400.00"), "gas", new BigDecimal("80.00"));
        var average =
                Map.of("groceries", new BigDecimal("500.00"), "pets", new BigDecimal("30.00"));

        var totalsOut = PeerSpending.comparedTotal(mine, average);

        assertThat(totalsOut.mine()).isEqualByComparingTo("400.00");
        assertThat(totalsOut.average()).isEqualByComparingTo("500.00");
    }
}
