package com.rankedfinance.ranks;

import com.rankedfinance.common.UserWriteLock;
import com.rankedfinance.ranks.RankRepository.Change;
import com.rankedfinance.ranks.RankRepository.State;
import com.rankedfinance.user.UserRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Works out the rank each day. It stores what each owner-local day's numbers qualify for (one row
 * per day), then runs the buffer over the newest days to decide the rank held, and writes a history
 * row when that changes. The rules themselves live in the pure {@link RankEvaluator} and {@link
 * RankBuffer}; this class only joins them to the database.
 *
 * <p>Runs at startup and every 15 minutes, 5 minutes after each snapshot fill. A second run on the
 * same day only updates that day's row, so it never counts a day twice.
 */
@Component
public class RankDaily {

    private static final Logger log = LoggerFactory.getLogger(RankDaily.class);

    private final RankFactsService facts;
    private final RankRepository ranks;
    private final UserRepository users;
    private final UserWriteLock userWriteLock;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public RankDaily(
            RankFactsService facts,
            RankRepository ranks,
            UserRepository users,
            UserWriteLock userWriteLock,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.facts = facts;
        this.ranks = ranks;
        this.users = users;
        this.userWriteLock = userWriteLock;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    // After the snapshot fill (3) and the derived history (4), so each day's balances exist.
    @EventListener(ApplicationReadyEvent.class)
    @Order(5)
    void runOnStartup() {
        run();
    }

    /** One user's failure never stops the others or the scheduler. */
    @Scheduled(cron = "0 5/15 * * * *")
    public void run() {
        List<UUID> userIds;
        try {
            userIds = users.allIds();
        } catch (RuntimeException e) {
            log.warn("Could not list users for the daily rank evaluation");
            return;
        }
        for (UUID userId : userIds) {
            try {
                evaluate(userId);
            } catch (RuntimeException e) {
                // Nothing from the exception is logged: it could carry ids.
                log.warn("Could not evaluate the daily rank");
            }
        }
    }

    /**
     * Brings the user's rank up to today. Every day since the last stored one is evaluated from
     * that day's own balances first (the app may have been down), and only then does the buffer
     * run, once per day in date order, so a missed-days run ends where daily runs would have.
     */
    public void evaluate(UUID userId) {
        // "Today" is the owner's date, not the server's.
        LocalDate today = LocalDate.now(clock.withZone(users.timeZone(userId)));
        transaction.executeWithoutResult(
                status -> {
                    userWriteLock.lock(userId);
                    Optional<LocalDate> latest = ranks.latestDay(userId);
                    if (latest.isPresent() && latest.get().isAfter(today)) {
                        // The owner's date moved back (a time zone change). That day is already
                        // stored; evaluating an older "today" would put the days out of order.
                        return;
                    }
                    // Today's row is written again on every run, so it follows today's numbers.
                    LocalDate from =
                            latest.filter(day -> day.isBefore(today))
                                    .map(day -> day.plusDays(1))
                                    .orElse(today);
                    advance(userId, from, today);
                });
    }

    /**
     * Builds the rank rows for a date range, for a user with none: the same steps as {@link
     * #evaluate}, with each history row dated on the day the change happened.
     */
    public void replay(UUID userId, LocalDate from, LocalDate to) {
        transaction.executeWithoutResult(
                status -> {
                    userWriteLock.lock(userId);
                    advance(userId, from, to);
                });
    }

    /**
     * Stores each day from {@code from} through {@code to}, then applies the buffer once per day,
     * oldest first. The days must follow the newest stored day with no gap.
     */
    private void advance(UUID userId, LocalDate from, LocalDate to) {
        RankFactsService.Context context = facts.context(userId, from, to);
        RankRules rules = context.rules();
        // datesUntil leaves out its end, like a JS range helper, so add a day to include it.
        List<LocalDate> dates = from.datesUntil(to.plusDays(1)).toList();
        for (LocalDate date : dates) {
            RankResult result = RankEvaluator.evaluate(facts.factsFor(context, date), rules);
            ranks.upsertDay(userId, date, result.qualifying());
        }

        // The buffer never reads more than its longest count, so the newest day needs that many
        // rows and each older new day needs one more.
        int longest = rules.longestBuffer();
        List<Optional<Rank>> stored = ranks.lastDays(userId, dates.size() + longest - 1);
        Optional<State> state = ranks.state(userId);
        boolean started = state.isPresent();
        Optional<Rank> held = state.flatMap(State::rank);

        for (int i = 0; i < dates.size(); i++) {
            LocalDate date = dates.get(i);
            // stored is newest first, so the oldest new day sits furthest from the front.
            int newest = dates.size() - 1 - i;
            List<Optional<Rank>> days =
                    stored.subList(newest, Math.min(newest + longest, stored.size()));
            Optional<Rank> next = RankBuffer.next(held, days, rules);
            if (!started) {
                record(userId, date, next, Change.STARTED, false);
            } else if (isAbove(next, held)) {
                // Asked before the row is added, so earning a rank the first time isn't one.
                boolean comeback = ranks.heldBefore(userId, next.orElseThrow());
                record(userId, date, next, Change.EARNED, comeback);
            } else if (!next.equals(held)) {
                record(userId, date, next, Change.DROPPED, false);
            }
            started = true;
            held = next;
        }
    }

    private void record(
            UUID userId, LocalDate date, Optional<Rank> rank, Change change, boolean comeback) {
        ranks.saveState(userId, rank, date);
        ranks.addHistory(userId, date, rank, change, comeback);
    }

    /** No rank at all is below Iron. */
    private static boolean isAbove(Optional<Rank> next, Optional<Rank> held) {
        return next.isPresent() && (held.isEmpty() || next.get().compareTo(held.get()) > 0);
    }
}
