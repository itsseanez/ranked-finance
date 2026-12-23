package com.rankedfinance.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.reports.ReportSetup.FilterSetup;
import com.rankedfinance.reports.ReportSetup.PeriodSetup;
import com.rankedfinance.reports.ReportSetup.SectionSetup;
import com.rankedfinance.reports.ReportSetupRepository.SavedReportRow;
import com.rankedfinance.user.UserRepository;
import java.util.List;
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
    // v1 allows one user row, so "another user" is just a different id: every query is scoped.
    UUID other = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        owner = TestOwner.create(users);
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private static ReportSetup setup(String firstView) {
        return new ReportSetup(
                List.of(
                        new SectionSetup("spending", false, firstView),
                        new SectionSetup("cash_flow", true, "chart")),
                new PeriodSetup("relative", "month", null),
                new FilterSetup(List.of(UUID.randomUUID()), List.of("groceries"), List.of()));
    }

    @Test
    void layoutRoundTripsAndUpserts() {
        ReportSetup first = setup("bars");
        ReportSetup second =
                new ReportSetup(List.of(new SectionSetup("net_worth", false, "table")), null, null);

        assertThat(repo.layout(owner)).isEmpty();
        repo.saveLayout(owner, first);
        assertThat(repo.layout(owner)).contains(first);
        repo.saveLayout(owner, second);

        assertThat(repo.layout(owner)).contains(second);
        assertThat(repo.layout(other)).isEmpty();
    }

    @Test
    void savedReportCrudIsScopedToTheUser() {
        ReportSetup original = setup("bars");
        UUID id = repo.create(owner, "Monthly", original);

        SavedReportRow found = repo.find(owner, id).orElseThrow();
        assertThat(found.name()).isEqualTo("Monthly");
        assertThat(found.setup()).isEqualTo(original);
        assertThat(found.updatedAt()).isNotNull();

        assertThat(repo.find(other, id)).isEmpty();
        assertThat(repo.update(other, id, "Hacked", setup("donut"))).isFalse();
        assertThat(repo.delete(other, id)).isFalse();
        SavedReportRow unchanged = repo.find(owner, id).orElseThrow();
        assertThat(unchanged.name()).isEqualTo("Monthly");
        assertThat(unchanged.setup()).isEqualTo(original);

        ReportSetup donut = setup("donut");
        assertThat(repo.update(owner, id, "Renamed", donut)).isTrue();
        assertThat(repo.find(owner, id).orElseThrow().name()).isEqualTo("Renamed");
        assertThat(repo.find(owner, id).orElseThrow().setup()).isEqualTo(donut);
        assertThat(repo.update(owner, UUID.randomUUID(), "x", original)).isFalse();
        assertThat(repo.delete(owner, id)).isTrue();
        assertThat(repo.find(owner, id)).isEmpty();
        assertThat(repo.delete(owner, id)).isFalse();
    }

    @Test
    void listIsOrderedByNameIgnoringCase() {
        repo.create(owner, "b", setup("bars"));
        repo.create(owner, "A", setup("bars"));
        repo.create(owner, "c", setup("bars"));

        assertThat(repo.list(owner))
                .extracting(SavedReportRow::name)
                .containsExactly("A", "b", "c");
        assertThat(repo.list(other)).isEmpty();
    }

    @Test
    void nameTakenIgnoresCaseAndCanExcludeItself() {
        UUID id = repo.create(owner, "Monthly", setup("bars"));

        assertThat(repo.nameTaken(owner, "monthly", null)).isTrue();
        assertThat(repo.nameTaken(owner, "monthly", UUID.randomUUID())).isTrue();
        assertThat(repo.nameTaken(owner, "monthly", id)).isFalse();
        assertThat(repo.nameTaken(owner, "Yearly", null)).isFalse();
        assertThat(repo.nameTaken(other, "Monthly", null)).isFalse();
    }

    // Runs outside the test transaction: the refused insert would abort it and break the cleanup.
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void uniqueIndexRefusesASecondNameDifferingOnlyInCase() {
        repo.create(owner, "Monthly", setup("bars"));

        // The users table allows one row and the app role can't lift the foreign key, so a second
        // user's insert can't run here; check instead that the index is unique per user.
        String definition =
                jdbc.sql(
                                "select indexdef from pg_indexes where indexname = 'saved_reports_user_name'")
                        .query(String.class)
                        .single();
        assertThat(definition).contains("UNIQUE", "(user_id, lower(name))");

        assertThatThrownBy(() -> repo.create(owner, "monthly", setup("bars")))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void countCountsOnlyTheUsersReports() {
        assertThat(repo.count(owner)).isZero();
        repo.create(owner, "One", setup("bars"));
        repo.create(owner, "Two", setup("bars"));

        assertThat(repo.count(owner)).isEqualTo(2);
        assertThat(repo.count(other)).isZero();
    }
}
