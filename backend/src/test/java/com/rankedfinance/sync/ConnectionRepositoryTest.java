package com.rankedfinance.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.user.UserRepository;
import java.time.Instant;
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
@Import({TestcontainersConfiguration.class, ConnectionRepository.class, UserRepository.class})
class ConnectionRepositoryTest {

    @Autowired ConnectionRepository connections;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID household;

    @BeforeEach
    void createOwner() {
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
    }

    private UUID insert(String externalId) {
        return connections.insert(
                household, owner, "plaid", externalId, "ins_1", "Test Bank", new byte[] {1, 2, 3});
    }

    @Test
    void logoIsStoredAndReadInItsHouseholdOnly() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 1, 2};
        UUID withLogo =
                connections.insert(
                        household,
                        owner,
                        "plaid",
                        "item-logo",
                        "ins_1",
                        "Test Bank",
                        png,
                        new byte[] {1},
                        "shared");
        UUID without = insert("item-plain");

        assertThat(connections.logo(household, owner, withLogo)).contains(png);
        assertThat(connections.logo(household, owner, without)).isEmpty();
        assertThat(connections.logo(UUID.randomUUID(), owner, withLogo)).isEmpty();
    }

    @Test
    void externalIdIsUniquePerProvider() {
        insert("item-1");
        assertThat(connections.findByExternalId(household, "plaid", "item-1")).isPresent();
        assertThat(connections.findByExternalId(household, "plaid", "other")).isEmpty();
        assertThat(connections.findByExternalId(UUID.randomUUID(), "plaid", "item-1")).isEmpty();

        // Last: a failed statement aborts the surrounding test transaction in Postgres.
        assertThatThrownBy(() -> insert("item-1"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void countIncludesRemovedConnections() {
        UUID a = insert("item-1");
        insert("item-2");
        connections.setStatus(household, a, "removed");

        assertThat(connections.countAll("plaid")).isEqualTo(2);
        assertThat(connections.countAll("simplefin")).isZero();
    }

    @Test
    void catchUpSkipsRemovedAndRevoked() {
        UUID active = insert("item-1");
        UUID reconnect = insert("item-2");
        UUID removed = insert("item-3");
        UUID revoked = insert("item-4");
        connections.setStatus(household, reconnect, "needs_reconnect");
        connections.setStatus(household, removed, "removed");
        connections.setStatus(household, revoked, "revoked");

        assertThat(connections.dueForCatchUp(household, Instant.parse("2026-12-05T00:00:00Z")))
                .extracting(Connection::id)
                .containsExactlyInAnyOrder(active, reconnect);
    }

    @Test
    void catchUpSkipsRecentlyAttempted() {
        UUID recent = insert("item-1");
        UUID old = insert("item-2");
        insert("item-3"); // never attempted: due
        Instant cutoff = Instant.parse("2026-12-05T00:00:00Z");
        connections.markSyncAttempt(household, recent, cutoff.plusSeconds(60));
        connections.markSyncAttempt(household, old, cutoff.minusSeconds(60));

        assertThat(connections.dueForCatchUp(household, cutoff))
                .extracting(Connection::id)
                .doesNotContain(recent)
                .contains(old)
                .hasSize(2);
    }

    @Test
    void syncResultClearsNeedsReconnectButKeepsTheDisconnectDate() {
        UUID id = insert("item-1");
        connections.setStatus(household, id, "needs_reconnect");
        connections.setDisconnectAt(household, id, Instant.parse("2027-01-01T00:00:00Z"));
        Instant when = Instant.parse("2026-12-05T10:00:00Z");

        connections.saveSyncResult(household, id, "cursor-2", when);

        Connection c = connections.findById(household, id).orElseThrow();
        assertThat(c.status()).isEqualTo("active");
        // Syncs keep working until Plaid's cutoff; only a reconnect through Link clears it.
        assertThat(c.disconnectAt()).isEqualTo(Instant.parse("2027-01-01T00:00:00Z"));
        assertThat(c.syncCursor()).isEqualTo("cursor-2");
        assertThat(c.lastSuccessfulUpdate()).isEqualTo(when);
        assertThat(connections.lockForSync(household, id)).isPresent();
        assertThat(connections.findAll(household)).hasSize(1);
        assertThat(connections.findById(UUID.randomUUID(), id)).isEmpty();
        assertThat(c.toString()).doesNotContain("encryptedCredential");
        assertThat(c.householdId()).isEqualTo(household);
        assertThat(c.linkedByUserId()).isEqualTo(owner);
        assertThat(c.defaultVisibility()).isEqualTo("shared");

        connections.setNewAccountsAvailable(household, id, true);
        assertThat(connections.findById(household, id).orElseThrow().newAccountsAvailable())
                .isTrue();
    }

    @Test
    void catchUpIsPerHousehold() {
        UUID other =
                TestOwner.householdOf(jdbc, TestOwner.createPerson(jdbc, "o@example.com", "O"));
        insert("item-1");

        assertThat(connections.dueForCatchUp(other, Instant.parse("2026-12-05T00:00:00Z")))
                .isEmpty();
    }

    // A bank whose accounts are all someone else's private ones stays out of their sight.
    @Test
    void aPersonSeesConnectionsTheyLinkedOrWithASharedAccount() {
        UUID member = TestOwner.addMember(jdbc, household, "m@example.com", "Mo");
        UUID mine = insert("item-1");
        UUID membersPrivate =
                connections.insert(
                        household,
                        member,
                        "plaid",
                        "item-2",
                        "ins_1",
                        "Bank",
                        null,
                        new byte[] {1},
                        "private");
        connections.setDefaultVisibility(household, membersPrivate, "private");
        jdbc.sql(
                        """
                        insert into accounts (id, household_id, owner_user_id, added_by_user_id,
                                              connection_id, source, name, kind, currency,
                                              provider_account_id, visibility)
                        values (gen_random_uuid(), :h, :m, :m, :c, 'provider', 'Secret', 'cash',
                                'USD', 'acc-1', 'private')
                        """)
                .param("h", household)
                .param("m", member)
                .param("c", membersPrivate)
                .update();

        assertThat(connections.findVisible(household, owner))
                .extracting(Connection::id)
                .containsExactly(mine);
        // The owner's bank has no accounts yet, so only the owner sees it.
        assertThat(connections.findVisible(household, member))
                .extracting(Connection::id)
                .containsExactly(membersPrivate);
        assertThat(connections.findVisibleById(household, owner, membersPrivate)).isEmpty();
        assertThat(connections.findVisibleById(household, member, membersPrivate)).isPresent();

        // Once one of its accounts is shared, everyone sees the bank.
        jdbc.sql("update accounts set visibility = 'shared' where connection_id = :c")
                .param("c", membersPrivate)
                .update();
        assertThat(connections.findVisibleById(household, owner, membersPrivate)).isPresent();
    }
}
