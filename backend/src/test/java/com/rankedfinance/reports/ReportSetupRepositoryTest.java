package com.rankedfinance.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.cards.CardItem;
import com.rankedfinance.reports.ReportSetup.FilterSetup;
import com.rankedfinance.reports.ReportSetup.PeriodSetup;
import com.rankedfinance.reports.ReportSetup.SectionSetup;
import com.rankedfinance.reports.ReportSetupRepository.SavedReportRow;
import com.rankedfinance.user.UserRepository;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Covers the layout and saved report SQL against real Postgres. */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfiguration.class, ReportSetupRepository.class, UserRepository.class})
class ReportSetupRepositoryTest {

    @Autowired ReportSetupRepository repo;
    @Autowired UserRepository users;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID household;
    // Another person's layout, or another household's reports: a different id, since every query
    // is scoped by it.
    UUID other = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private static ReportSetup setup(String firstView) {
        return new ReportSetup(
                List.of(
                        new SectionSetup("spending", false, firstView, null),
                        new SectionSetup("cash_flow", true, "chart", null)),
                new PeriodSetup("relative", "month", null),
                new FilterSetup(List.of(UUID.randomUUID()), List.of("groceries"), List.of()),
                "me",
                null);
    }

    @Test
    void cardViewsRoundTrip() {
        ReportSetup layout =
                new ReportSetup(
                        List.of(
                                new SectionSetup(
                                        "spending", false, "donut", Map.of("merchants", "table"))),
                        null,
                        null,
                        null,
                        null);
        repo.saveLayout(owner, layout);
        assertThat(repo.layout(owner)).contains(layout);
    }

    @Test
    void layoutRoundTripsAndUpserts() {
        ReportSetup first = setup("bars");
        ReportSetup second =
                new ReportSetup(
                        List.of(new SectionSetup("net_worth", false, "table", null)),
                        null,
                        null,
                        null,
                        null);

        assertThat(repo.layout(owner)).isEmpty();
        repo.saveLayout(owner, first);
        assertThat(repo.layout(owner)).contains(first);
        repo.saveLayout(owner, second);

        assertThat(repo.layout(owner)).contains(second);
        assertThat(repo.layout(other)).isEmpty();
    }

    @Test
    void savedReportCrudIsScopedToTheHousehold() {
        ReportSetup original = setup("bars");
        UUID id = repo.create(household, "Monthly", original);

        SavedReportRow found = repo.find(household, id).orElseThrow();
        assertThat(found.name()).isEqualTo("Monthly");
        assertThat(found.setup()).isEqualTo(original);
        assertThat(found.updatedAt()).isNotNull();

        assertThat(repo.find(other, id)).isEmpty();
        assertThat(repo.update(other, id, "Hacked", setup("donut"))).isFalse();
        assertThat(repo.delete(other, id)).isFalse();
        SavedReportRow unchanged = repo.find(household, id).orElseThrow();
        assertThat(unchanged.name()).isEqualTo("Monthly");
        assertThat(unchanged.setup()).isEqualTo(original);

        ReportSetup donut = setup("donut");
        assertThat(repo.update(household, id, "Renamed", donut)).isTrue();
        assertThat(repo.find(household, id).orElseThrow().name()).isEqualTo("Renamed");
        assertThat(repo.find(household, id).orElseThrow().setup()).isEqualTo(donut);
        assertThat(repo.update(household, UUID.randomUUID(), "x", original)).isFalse();
        assertThat(repo.delete(household, id)).isTrue();
        assertThat(repo.find(household, id)).isEmpty();
        assertThat(repo.delete(household, id)).isFalse();
    }

    @Test
    void listIsOrderedByNameIgnoringCase() {
        repo.create(household, "b", setup("bars"));
        repo.create(household, "A", setup("bars"));
        repo.create(household, "c", setup("bars"));

        assertThat(repo.list(household))
                .extracting(SavedReportRow::name)
                .containsExactly("A", "b", "c");
        assertThat(repo.list(other)).isEmpty();
    }

    @Test
    void nameTakenIgnoresCaseAndCanExcludeItself() {
        UUID id = repo.create(household, "Monthly", setup("bars"));

        assertThat(repo.nameTaken(household, "monthly", null)).isTrue();
        assertThat(repo.nameTaken(household, "monthly", UUID.randomUUID())).isTrue();
        assertThat(repo.nameTaken(household, "monthly", id)).isFalse();
        assertThat(repo.nameTaken(household, "Yearly", null)).isFalse();
        assertThat(repo.nameTaken(other, "Monthly", null)).isFalse();
    }

    // Runs outside the test transaction: the refused insert would abort it and break the cleanup.
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void uniqueIndexRefusesASecondNameDifferingOnlyInCase() {
        repo.create(household, "Monthly", setup("bars"));

        // Names are unique per household, whoever in it saved the report.
        String definition =
                jdbc.sql(
                                "select indexdef from pg_indexes"
                                        + " where indexname = 'saved_reports_household_name'")
                        .query(String.class)
                        .single();
        assertThat(definition).contains("UNIQUE", "(household_id, lower(name))");

        assertThatThrownBy(() -> repo.create(household, "monthly", setup("bars")))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void countCountsOnlyTheHouseholdsReports() {
        assertThat(repo.count(household)).isZero();
        repo.create(household, "One", setup("bars"));
        repo.create(household, "Two", setup("bars"));

        assertThat(repo.count(household)).isEqualTo(2);
        assertThat(repo.count(other)).isZero();
    }

    @Test
    void savedCardsRoundTripInOrder() {
        ReportSetup setup =
                new ReportSetup(
                        List.of(new SectionSetup("net_worth", false, "chart", null)),
                        null,
                        null,
                        null,
                        "net_worth",
                        Map.of(
                                "net_worth",
                                List.of(
                                        new CardItem("debt", false),
                                        new CardItem("assets", true),
                                        new CardItem("net_worth", false))));

        UUID id = repo.create(household, "Debt first", setup);

        assertThat(repo.find(household, id).orElseThrow().setup()).isEqualTo(setup);
    }

    /** A report saved before cards existed has no such field in its JSON. */
    @Test
    void aSetupStoredWithoutCardsReadsAsNull() {
        UUID id = repo.create(household, "Old", setup("bars"));
        jdbc.sql("update saved_reports set setup = setup - 'cards' where id = :id")
                .param("id", id)
                .update();

        assertThat(repo.find(household, id).orElseThrow().setup().cards()).isNull();
    }
}
