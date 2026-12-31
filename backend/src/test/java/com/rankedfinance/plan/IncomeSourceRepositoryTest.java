package com.rankedfinance.plan;

import static com.rankedfinance.plan.IncomeSourceBuilder.source;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfiguration.class, IncomeSourceRepository.class, AccountRepository.class})
class IncomeSourceRepositoryTest {

    @Autowired IncomeSourceRepository sources;
    @Autowired AccountRepository accounts;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID household;

    @BeforeEach
    void setUp() {
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
    }

    private UUID checking() {
        return accounts.insertManual(
                household,
                owner,
                new NewManualAccount(
                        "Checking",
                        null,
                        null,
                        AccountKind.CASH,
                        "USD",
                        null,
                        null,
                        UpdateReminder.MONTHLY));
    }

    private static BigDecimal d(String s) {
        return s == null ? null : new BigDecimal(s);
    }

    private static IncomeSource.Details full(
            UUID account, UUID earner, String low, String high, boolean active) {
        return new IncomeSource.Details(
                "Bar",
                IncomeType.PER_DIEM,
                PaySchedule.SEMIMONTHLY,
                d("640.00"),
                d(low),
                d(high),
                d("125.50"),
                account,
                earner,
                "BAR",
                active);
    }

    /** Inserts a source created at this minute: a test transaction's now() never moves. */
    private UUID insertAt(int minute, IncomeSourceBuilder source) {
        UUID id = sources.insert(household, source.details());
        jdbc.sql(
                        "update income_sources set created_at = timestamptz '2026-12-01 00:00Z'"
                                + " + make_interval(mins => :minute) where id = :id")
                .param("minute", minute)
                .param("id", id)
                .update();
        return id;
    }

    @Test
    void everyFieldComesBack() {
        IncomeSource.Details details = full(checking(), owner, "520.00", "980.00", true);

        UUID id = sources.insert(household, details);

        assertThat(sources.find(household, id)).contains(new IncomeSource(id, details));
        assertThat(sources.list(household)).containsExactly(new IncomeSource(id, details));
        assertThat(sources.active(household)).containsExactly(new IncomeSource(id, details));
    }

    @Test
    void optionalFieldsCanBeEmpty() {
        IncomeSource.Details details = source().details();

        UUID id = sources.insert(household, details);

        assertThat(sources.find(household, id)).contains(new IncomeSource(id, details));
    }

    @Test
    void activeSourcesComeFirstThenOldest() {
        insertAt(1, source().name("paused").inactive());
        insertAt(3, source().name("newer"));
        insertAt(2, source().name("older"));

        assertThat(sources.list(household))
                .extracting(IncomeSource::name)
                .containsExactly("older", "newer", "paused");
        assertThat(sources.active(household))
                .extracting(IncomeSource::name)
                .containsExactly("older", "newer");
    }

    @Test
    void updateReplacesEverythingAPersonSets() {
        UUID id = sources.insert(household, source().details());
        IncomeSource.Details changed = full(checking(), owner, "1.00", null, false);

        assertThat(sources.update(household, id, changed)).isTrue();
        assertThat(sources.find(household, id)).contains(new IncomeSource(id, changed));

        assertThat(sources.update(household, id, source().details())).isTrue();
        assertThat(sources.find(household, id).orElseThrow().accountId()).isNull();
        assertThat(sources.update(household, UUID.randomUUID(), changed)).isFalse();
    }

    @Test
    void deleteRemovesIt() {
        UUID id = sources.insert(household, source().details());

        assertThat(sources.delete(household, id)).isTrue();
        assertThat(sources.delete(household, id)).isFalse();
        assertThat(sources.list(household)).isEmpty();
    }

    @Test
    void deletingTheAccountOrTheEarnerKeepsTheSource() {
        UUID account = checking();
        UUID earner = TestOwner.addMember(jdbc, household, "sam@example.com", "Sam");
        UUID id = sources.insert(household, full(account, earner, null, null, true));

        accounts.delete(household, account);
        jdbc.sql("delete from users where id = :id").param("id", earner).update();

        IncomeSource left = sources.find(household, id).orElseThrow();
        assertThat(left.accountId()).isNull();
        assertThat(left.earnerUserId()).isNull();
        assertThat(left.name()).isEqualTo("Bar");
    }

    @Test
    void theRangeMustRunFromLowToHigh() {
        sources.insert(household, full(null, null, "500.00", "500.00", true));

        // Last: a failed statement ends the test's transaction.
        assertThatThrownBy(
                        () -> sources.insert(household, full(null, null, "500.01", "500.00", true)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void dismissalsAreRememberedOnceAndCanBeCleared() {
        assertThat(sources.dismissedMatchKeys(household)).isEmpty();

        sources.dismiss(household, "a:ACME");
        sources.dismiss(household, "a:ACME");
        sources.dismiss(household, "a:BAR");
        assertThat(sources.dismissedMatchKeys(household))
                .containsExactlyInAnyOrder("a:ACME", "a:BAR");

        sources.clearDismissal(household, "a:ACME");
        assertThat(sources.dismissedMatchKeys(household)).containsExactly("a:BAR");
    }

    // Without entering the other household, so this checks the queries' own "where household_id",
    // not only row-level security (RowLevelSecurityTest covers that).
    @Test
    void anotherHouseholdsSourcesAreInvisible() {
        UUID mine = sources.insert(household, source().details());
        sources.dismiss(household, "a:ACME");
        UUID other =
                TestOwner.householdOf(
                        jdbc, TestOwner.createPerson(jdbc, "other@example.com", "Other"));

        assertThat(sources.list(other)).isEmpty();
        assertThat(sources.active(other)).isEmpty();
        assertThat(sources.find(other, mine)).isEmpty();
        assertThat(sources.update(other, mine, source().name("Taken").details())).isFalse();
        assertThat(sources.delete(other, mine)).isFalse();
        assertThat(sources.dismissedMatchKeys(other)).isEmpty();
        sources.clearDismissal(other, "a:ACME");

        assertThat(sources.list(household))
                .extracting(IncomeSource::name)
                .isEqualTo(List.of("Pay"));
        assertThat(sources.dismissedMatchKeys(household)).containsExactly("a:ACME");
    }
}
