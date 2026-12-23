package com.rankedfinance.ranks;

import com.rankedfinance.common.HouseholdContext;
import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.households.HouseholdRepository;
import com.rankedfinance.ranks.RankBuffer.Day;
import com.rankedfinance.ranks.RankRepository.Change;
import com.rankedfinance.ranks.RankRepository.HistoryEntry;
import com.rankedfinance.ranks.RankRepository.State;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.Role;
import com.rankedfinance.user.UserRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * Works out the rank each day. It stores every rank's outcome for each owner-local day (one row per
 * day; a day the app missed is stored as skipped), then runs the buffer over the newest evaluated
 * days to decide the rank held, and writes a history row when that changes. The rules themselves
 * live in the pure {@link RankEvaluator} and {@link RankBuffer}; this class only joins them to the
 * database.
 *
 * <p>The first rank is instant, and stays so until the end of the owner-local day it started on:
 * each run that day sets the rank to what today's numbers meet. From the next day a change goes
 * through the buffer: a promotion is still immediate, and a drop waits out the rule's grace.
 *
 * <p>Runs at startup, every 15 minutes (5 minutes after each snapshot fill), and right after an
 * account change (see {@code AccountsChangedListener}). A second run on the same day only updates
 * that day's row, so it never counts a day twice.
 */
@Component
public class RankDaily {

    private static final Logger log = LoggerFactory.getLogger(RankDaily.class);

    private final RankFactsService facts;
    private final RankRepository ranks;
    private final UserRepository users;
    private final HouseholdRepository households;
    private final MembershipRepository memberships;
    private final HouseholdWriteLock writeLock;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public RankDaily(
            RankFactsService facts,
            RankRepository ranks,
            UserRepository users,
            HouseholdRepository households,
            MembershipRepository memberships,
            HouseholdWriteLock writeLock,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.facts = facts;
        this.ranks = ranks;
        this.users = users;
        this.households = households;
        this.memberships = memberships;
        this.writeLock = writeLock;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    // After the snapshot fill (3) and the derived history (4), so today's balances are in.
    @EventListener(ApplicationReadyEvent.class)
    @Order(5)
    void runOnStartup() {
        run();
    }

    /** Once per household. One household's failure never stops the others or the scheduler. */
    @Scheduled(cron = "0 5/15 * * * *")
    public void run() {
        List<UUID> householdIds;
        try {
            householdIds = households.allIds();
        } catch (RuntimeException e) {
            log.warn("Could not list households for the daily rank evaluation");
            return;
        }
        for (UUID householdId : householdIds) {
            try {
                HouseholdContext.run(householdId, () -> evaluateHousehold(householdId));
            } catch (RuntimeException e) {
                // Nothing from the exception is logged: it could carry ids.
                log.warn("Could not evaluate the daily rank");
            }
        }
    }

    /**
     * Brings the user's rank up to today. Only today is worked out from the numbers. A day the app
     * missed (it was down) is stored as skipped: its transactions may not have synced yet, so
     * judging it now could write a wrong drop dated in the past, and a skipped day neither counts
     * toward a grace period nor cancels one.
     */
    public void evaluate(UUID userId) {
        transaction.executeWithoutResult(
                status -> {
                    writeLock.lockForUser(userId);
                    // Read once, after any wait for the lock, and passed to everything below, so
                    // a run near midnight has one "today". It is the owner's date, not the
                    // server's.
                    LocalDate today = today(userId);
                    Optional<LocalDate> latest = ranks.latestDay(userId);
                    if (latest.isPresent() && latest.get().isAfter(today)) {
                        // The owner's date moved back (a time zone change). That day is already
                        // stored; evaluating an older "today" would put the days out of order.
                        return;
                    }
                    if (latest.isPresent() && latest.get().isBefore(today)) {
                        // datesUntil leaves out its end: every day after the last one, up to
                        // yesterday.
                        ranks.upsertSkipped(
                                userId, latest.get().plusDays(1).datesUntil(today).toList());
                    }
                    // Today's row is written again on every run, so it follows today's numbers.
                    // Its balances need no snapshot row: an account without one today uses its
                    // latest balance.
                    RankFactsService.Context context = facts.context(userId, today, today, today);
                    advance(userId, context.rules(), Map.of(today, day(context, today)));
                });
    }

    /**
     * Builds the rank rows for a date range, for a user who has never had a rank: every day is
     * worked out from that day's own balances, and each history row is dated on the day the change
     * happened. Throws when the user has a rank or a history, or a stored day outside the range.
     *
     * <p>Every day is evaluated: none is skipped, and no account is stale on a past day. Stored
     * days inside the range are allowed and written again. Without a rank they can only be days
     * that met nothing (or were skipped), which the daily job stores before the first account.
     */
    public void replay(UUID userId, LocalDate from, LocalDate to) {
        transaction.executeWithoutResult(
                status -> {
                    writeLock.lockForUser(userId);
                    if (ranks.state(userId).isPresent()
                            || !ranks.history(userId, 1).isEmpty()
                            || ranks.hasDayOutside(userId, from, to)) {
                        // A fixed message: nothing about the user is echoed.
                        throw new IllegalStateException(
                                "Replay needs a user who has never had a rank.");
                    }
                    RankFactsService.Context context =
                            facts.context(userId, today(userId), from, to);
                    Map<LocalDate, Day> days = new LinkedHashMap<>();
                    // datesUntil leaves out its end, so add a day to include it.
                    from.datesUntil(to.plusDays(1))
                            .forEach(date -> days.put(date, day(context, date)));
                    advance(userId, context.rules(), days);
                });
    }

    /** Every rank's outcome on one day. */
    private Day day(RankFactsService.Context context, LocalDate date) {
        return Day.of(RankEvaluator.evaluate(facts.factsFor(context, date), context.rules()));
    }

    /**
     * Stores the new evaluated days, then applies the buffer once per day, oldest first. The days
     * must be in date order and newer than every evaluated day already stored; skipped days are
     * never passed here.
     */
    private void advance(UUID userId, RankRules rules, Map<LocalDate, Day> newDays) {
        ranks.upsertDays(userId, newDays);
        List<LocalDate> dates = List.copyOf(newDays.keySet());

        // The buffer never reads more than the longest grace, so the newest day needs that many
        // evaluated rows and each older new day needs one more.
        int longest = rules.longestGrace();
        List<Day> stored = ranks.lastDays(userId, dates.size() + longest - 1);
        Optional<State> state = ranks.state(userId);
        boolean started = state.isPresent();
        Optional<Rank> held = state.flatMap(State::rank);
        boolean firstDay = started && isFirstDay(userId, state.get(), dates.getFirst());

        for (int i = 0; i < dates.size(); i++) {
            LocalDate date = dates.get(i);
            // stored is newest first, so the oldest new day sits furthest from the front.
            int newest = dates.size() - 1 - i;
            List<Day> days = stored.subList(newest, Math.min(newest + longest, stored.size()));
            if (i == 0 && firstDay) {
                // Still the day the rank started: setting up takes several steps, so the rank
                // follows today's numbers at once, the way the buffer treats a first rank (no
                // held rank). The one "started" row moves with it; nothing else is written.
                Optional<Rank> today = RankBuffer.next(Optional.empty(), days, rules);
                if (today.isEmpty()) {
                    ranks.clearStart(userId);
                    started = false;
                } else if (!today.equals(held)) {
                    ranks.moveStart(userId, today, date);
                }
                held = today;
                continue;
            }
            Optional<Rank> next = RankBuffer.next(held, days, rules);
            if (!started) {
                if (next.isEmpty()) {
                    // Nothing linked yet: the day is stored, but there is no rank to start at.
                    // The first day that meets Iron becomes the "started" row, at once.
                    continue;
                }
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

    /**
     * Whether {@code date} is still the owner-local day the rank started on: the rank began that
     * day and the "started" row is the only history there is.
     */
    private boolean isFirstDay(UUID userId, State state, LocalDate date) {
        if (!state.since().equals(date)) {
            return false;
        }
        List<HistoryEntry> history = ranks.history(userId, 2);
        return history.size() == 1
                && history.getFirst().change() == Change.STARTED
                && history.getFirst().date().equals(date);
    }

    private void record(
            UUID userId, LocalDate date, Optional<Rank> rank, Change change, boolean comeback) {
        ranks.saveState(userId, rank, date);
        ranks.addHistory(userId, date, rank, change, comeback);
    }

    private LocalDate today(UUID userId) {
        return LocalDate.now(clock.withZone(users.timeZone(userId)));
    }

    /**
     * Brings the household's rank up to today. Temporary: until the rank moves to the household
     * (its feature task), that is the rank of the household's first admin.
     */
    public void evaluateHousehold(UUID householdId) {
        adminOf(householdId).ifPresent(this::evaluate);
    }

    /**
     * The household's first admin, whose rows the per-person body below still works on. Temporary:
     * deleted when the rank evaluation moves to the household (its feature task).
     */
    private Optional<UUID> adminOf(UUID householdId) {
        return memberships.members(householdId).stream()
                .filter(m -> m.role() == Role.ADMIN)
                .map(MembershipRepository.Member::userId)
                .findFirst();
    }

    /** No rank at all is below Iron. */
    private static boolean isAbove(Optional<Rank> next, Optional<Rank> held) {
        return next.isPresent() && (held.isEmpty() || next.get().compareTo(held.get()) > 0);
    }
}
