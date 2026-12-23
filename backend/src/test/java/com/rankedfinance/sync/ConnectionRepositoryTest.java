package com.rankedfinance.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

    @BeforeEach
    void createOwner() {
        owner = TestOwner.create(jdbc);
    }

    private UUID insert(String externalId) {
        return connections.insert(
                owner, "plaid", externalId, "ins_1", "Test Bank", new byte[] {1, 2, 3});
    }

    @Test
    void logoIsStoredAndReadForItsOwnerOnly() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 1, 2};
        UUID withLogo =
                connections.insert(
                        owner, "plaid", "item-logo", "ins_1", "Test Bank", png, new byte[] {1});
        UUID without = insert("item-plain");

        assertThat(connections.logo(owner, withLogo)).contains(png);
        assertThat(connections.logo(owner, without)).isEmpty();
        assertThat(connections.logo(UUID.randomUUID(), withLogo)).isEmpty();
    }

    @Test
    void externalIdIsUniquePerProvider() {
        insert("item-1");
        assertThat(connections.findByExternalId("plaid", "item-1")).isPresent();
        assertThat(connections.findByExternalId("plaid", "other")).isEmpty();

        // Last: a failed statement aborts the surrounding test transaction in Postgres.
        assertThatThrownBy(() -> insert("item-1"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void countIncludesRemovedConnections() {
        UUID a = insert("item-1");
        insert("item-2");
        connections.setStatus(owner, a, "removed");

        assertThat(connections.countAll(owner, "plaid")).isEqualTo(2);
        assertThat(connections.countAll(owner, "simplefin")).isZero();
    }

    @Test
    void catchUpSkipsRemovedAndRevoked() {
        UUID active = insert("item-1");
        UUID reconnect = insert("item-2");
        UUID removed = insert("item-3");
        UUID revoked = insert("item-4");
        connections.setStatus(owner, reconnect, "needs_reconnect");
        connections.setStatus(owner, removed, "removed");
        connections.setStatus(owner, revoked, "revoked");

        assertThat(connections.dueForCatchUp(Instant.parse("2026-12-05T00:00:00Z")))
                .extracting(Connection::id)
                .containsExactlyInAnyOrder(active, reconnect);
    }

    @Test
    void catchUpSkipsRecentlyAttempted() {
        UUID recent = insert("item-1");
        UUID old = insert("item-2");
        insert("item-3"); // never attempted: due
        Instant cutoff = Instant.parse("2026-12-05T00:00:00Z");
        connections.markSyncAttempt(owner, recent, cutoff.plusSeconds(60));
        connections.markSyncAttempt(owner, old, cutoff.minusSeconds(60));

        assertThat(connections.dueForCatchUp(cutoff))
                .extracting(Connection::id)
                .doesNotContain(recent)
                .contains(old)
                .hasSize(2);
    }

    @Test
    void syncResultClearsNeedsReconnectButKeepsTheDisconnectDate() {
        UUID id = insert("item-1");
        connections.setStatus(owner, id, "needs_reconnect");
        connections.setDisconnectAt(owner, id, Instant.parse("2027-01-01T00:00:00Z"));
        Instant when = Instant.parse("2026-12-05T10:00:00Z");

        connections.saveSyncResult(owner, id, "cursor-2", when);

        Connection c = connections.findById(owner, id).orElseThrow();
        assertThat(c.status()).isEqualTo("active");
        // Syncs keep working until Plaid's cutoff; only a reconnect through Link clears it.
        assertThat(c.disconnectAt()).isEqualTo(Instant.parse("2027-01-01T00:00:00Z"));
        assertThat(c.syncCursor()).isEqualTo("cursor-2");
        assertThat(c.lastSuccessfulUpdate()).isEqualTo(when);
        assertThat(connections.lockForSync(owner, id)).isPresent();
        assertThat(connections.findAll(owner)).hasSize(1);
        assertThat(connections.findById(UUID.randomUUID(), id)).isEmpty();
        assertThat(c.toString()).doesNotContain("encryptedCredential");

        connections.setNewAccountsAvailable(owner, id, true);
        assertThat(connections.findById(owner, id).orElseThrow().newAccountsAvailable()).isTrue();
    }
}
