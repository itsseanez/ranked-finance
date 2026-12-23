package com.rankedfinance.sync;

import com.rankedfinance.common.HouseholdContext;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Applies a verified Plaid webhook. It only changes a flag or queues a job, so the endpoint can
 * answer within Plaid's 10 seconds; the sync itself runs later in SyncWorker (ADR 0020).
 *
 * <p>A webhook arrives with no session, so no household. It finds the connection's household
 * through the narrow lookup ({@link ConnectionRepository#householdFor}), then does its work inside
 * that household.
 */
@Component
public class WebhookEvents {

    static final String PROVIDER = "plaid";

    private static final Logger log = LoggerFactory.getLogger(WebhookEvents.class);

    private final ConnectionRepository connections;
    private final SyncJobRepository jobs;
    private final Clock clock;

    public WebhookEvents(ConnectionRepository connections, SyncJobRepository jobs, Clock clock) {
        this.connections = connections;
        this.jobs = jobs;
        this.clock = clock;
    }

    public void handle(ProviderEvent event) {
        switch (event) {
            case ProviderEvent.SyncAvailable e ->
                    withConnection(
                            e.externalId(),
                            c -> jobs.enqueue(c.householdId(), c.id(), clock.instant()));
            case ProviderEvent.LoginRequired e ->
                    withConnection(
                            e.externalId(),
                            c -> connections.setStatus(c.householdId(), c.id(), "needs_reconnect"));
            case ProviderEvent.DisconnectSoon e ->
                    withConnection(
                            e.externalId(),
                            c -> connections.setDisconnectAt(c.householdId(), c.id(), e.at()));
            case ProviderEvent.Revoked e ->
                    withConnection(
                            e.externalId(),
                            c -> connections.setStatus(c.householdId(), c.id(), "revoked"));
            case ProviderEvent.NewAccountsAvailable e ->
                    withConnection(
                            e.externalId(),
                            c ->
                                    connections.setNewAccountsAvailable(
                                            c.householdId(), c.id(), true));
            case ProviderEvent.Ignored e -> {}
        }
    }

    // A removed connection stays removed, and an unknown id changes nothing. The id is never
    // logged.
    private void withConnection(String externalId, Consumer<Connection> action) {
        Optional<UUID> household =
                externalId == null
                        ? Optional.empty()
                        : connections.householdFor(PROVIDER, externalId);
        if (household.isEmpty()) {
            ignored();
            return;
        }
        HouseholdContext.run(
                household.get(),
                () -> {
                    Optional<Connection> connection =
                            connections.findByExternalId(household.get(), PROVIDER, externalId);
                    if (connection.isEmpty() || "removed".equals(connection.get().status())) {
                        ignored();
                        return;
                    }
                    action.accept(connection.get());
                });
    }

    private static void ignored() {
        log.info("Webhook for an unknown connection ignored");
    }
}
