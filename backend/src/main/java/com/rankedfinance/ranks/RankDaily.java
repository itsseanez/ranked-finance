package com.rankedfinance.ranks;

import com.rankedfinance.common.HouseholdContext;
import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.ranks.RankBuffer.Day;
import com.rankedfinance.ranks.RankRepository.Change;
import com.rankedfinance.ranks.RankRepository.HistoryEntry;
import com.rankedfinance.ranks.RankRepository.State;
import com.rankedfinance.user.HouseholdRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.EnumMap;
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
 * Works out the household's rank each day: one rank per household, from its shared accounts. It
 * stores every rank's outcome for each household-local day (one row per day; a day the app missed
 * is stored as skipped), then runs the buffer over the newest evaluated days to decide the rank
 * held, and writes a history row when that changes. The rules themselves live in the pure {@link
 * RankEvaluator} and {@link RankBuffer}; this class only joins them to the database.
 *
 * <p>The first rank is instant, and stays so until the end of the household-local day it started
 * on: each run that day sets the rank to what today's numbers meet. From the next day a change goes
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
    private final HouseholdRepository households;
    private final HouseholdWriteLock writeLock;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public RankDaily(
            RankFactsService facts,
            RankRepository ranks,
            HouseholdRepository households,
            HouseholdWriteLock writeLock,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.facts = facts;
        this.ranks = ranks;
        this.households = households;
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
                HouseholdContext.run(householdId, () -> evaluate(householdId));
            } catch (RuntimeException e) {
                // Nothing from the exception is logged: it could carry ids.
                log.warn("Could not evaluate the daily rank");
            }
        }
    }

    /**
     * Brings the household's rank up to today. Only today is worked out from the numbers. A day the
     * app missed (it was down) is stored as skipped: its transactions may not have synced yet, so
     * judging it now could write a wrong drop dated in the past, and a skipped day neither counts
     * toward a grace period nor cancels one.
     */
    public void evaluate(UUID householdId) {
        transaction.executeWithoutResult(
                status -> {
                    writeLock.lock(householdId);
                    // Read once, after any wait for the lock, and passed to everything below, so
                    // a run near midnight has one "today". It is the household's date, not the
                    // server's.
                    LocalDate today = today(householdId);
                    Optional<LocalDate> latest = ranks.latestDay(householdId);
                    if (latest.isPresent() && latest.get().isAfter(today)) {
                        // The household's date moved back (a time zone change). That day is already
                        // stored; evaluating an older "today" would put the days out of order.
                        return;
                    }
                    if (latest.isPresent() && latest.get().isBefore(today)) {
                        // datesUntil leaves out its end: every day after the last one, up to
                        // yesterday.
                        ranks.upsertSkipped(
                                householdId, latest.get().plusDays(1).datesUntil(today).toList());
                    }
                    // Today's row is written again on every run, so it follows today's numbers.
                    // Its balances need no snapshot row: an account without one today uses its
                    // latest balance.
                    RankFactsService.Context context =
                            facts.context(householdId, today, today, today);
                    Day numbers = day(context, today);
                    takeBackIfUnmet(householdId, today, numbers);
                    advance(householdId, context.rules(), Map.of(today, numbers));
                });
    }

    /**
     * A rank earned today follows today's numbers until the day ends, so a balance typed by mistake
     * and corrected the same day leaves nothing behind. When today no longer meets the held rank,
     * what was earned today is taken back, and the caller then works out what today does meet. A
     * drop from earlier today stays, and from tomorrow the rank has its full grace.
     */
    private void takeBackIfUnmet(UUID householdId, LocalDate today, Day numbers) {
        Optional<Rank> held = ranks.state(householdId).flatMap(State::rank);
        if (held.isPresent() && !RankBuffer.allMetUpTo(numbers, held.get())) {
            ranks.takeBackEarnedOn(householdId, today);
        }
    }

    /**
     * Builds the rank rows for a date range, for a household that has never had a rank: every day
     * is worked out from that day's own balances, and each history row is dated on the day the
     * change happened. Throws when the household has a rank or a history, or a stored day outside
     * the range.
     *
     * <p>Every day is evaluated: none is skipped, and no account is stale on a past day. Stored
     * days inside the range are allowed and written again. Without a rank they can only be days
     * that met nothing (or were skipped), which the daily job stores before the first account.
     */
    public void replay(UUID householdId, LocalDate from, LocalDate to) {
        transaction.executeWithoutResult(
                status -> {
                    writeLock.lock(householdId);
                    if (ranks.state(householdId).isPresent()
                            || !ranks.history(householdId, 1).isEmpty()
                            || ranks.hasDayOutside(householdId, from, to)) {
                        // A fixed message: nothing about the household is echoed.
                        throw new IllegalStateException(
                                "Replay needs a household that has never had a rank.");
                    }
                    RankFactsService.Context context =
                            facts.context(householdId, today(householdId), from, to);
                    Map<LocalDate, Day> days = new LinkedHashMap<>();
                    // datesUntil leaves out its end, so add a day to include it.
                    from.datesUntil(to.plusDays(1))
                            .forEach(date -> days.put(date, day(context, date)));
                    advance(householdId, context.rules(), days);
                });
    }

    /**
     * Works out the ranks again from {@code from} on, with the accounts there are now: for an
     * account deleted permanently, from the day it was added. The history and the held rank go back
     * to how they stood before that day, then every stored day since is evaluated again. Days the
     * app missed stay skipped, and earlier days are untouched. Past days are judged with today's
     * settings (APRs, the emergency fund choice), which aren't stored per day.
     *
     * <p>Joins the caller's transaction when there is one, so it sees a delete not yet committed.
     */
    public void redoFrom(UUID householdId, LocalDate from) {
        transaction.executeWithoutResult(
                status -> {
                    writeLock.lock(householdId);
                    LocalDate today = today(householdId);
                    LocalDate start = from.isAfter(today) ? today : from;
                    ranks.rewindTo(householdId, start);
                    List<LocalDate> dates = ranks.evaluatedDatesFrom(householdId, start);
                    if (dates.isEmpty()) {
                        // Nothing stored since; the next evaluation starts from the rewound rank.
                        return;
                    }
                    RankFactsService.Context context =
                            facts.context(householdId, today, dates.getFirst(), dates.getLast());
                    Map<LocalDate, Day> days = new LinkedHashMap<>();
                    dates.forEach(date -> days.put(date, day(context, date)));
                    advance(householdId, context.rules(), days);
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
    private void advance(UUID householdId, RankRules rules, Map<LocalDate, Day> newDays) {
        ranks.upsertDays(householdId, newDays);
        List<LocalDate> dates = List.copyOf(newDays.keySet());

        // A met day only pauses a countdown, so a countdown can reach back further than its grace:
        // lookbackDays is the furthest any rank can read. The newest day needs that many
        // evaluated rows and each older new day needs one more. The dates come from the same
        // rows in the same order, so storedDates.get(i) is the date of stored.get(i).
        int lookback = rules.lookbackDays();
        List<Day> stored = ranks.lastDays(householdId, dates.size() + lookback - 1);
        List<LocalDate> storedDates = ranks.lastDates(householdId, dates.size() + lookback - 1);
        // Days before a rank was first held never count against it, so reaching a rank for the
        // first time starts with the full grace. Read once, then kept up to date below as ranks
        // are reached during this run (a replay can earn several before anything is read again).
        Map<Rank, LocalDate> firstHeld = new EnumMap<>(Rank.class);
        firstHeld.putAll(ranks.firstHeld(householdId));
        Optional<State> state = ranks.state(householdId);
        boolean started = state.isPresent();
        Optional<Rank> held = state.flatMap(State::rank);
        boolean firstDay = started && isFirstDay(householdId, state.get(), dates.getFirst());

        for (int i = 0; i < dates.size(); i++) {
            LocalDate date = dates.get(i);
            // stored is newest first, so the oldest new day sits furthest from the front.
            int newest = dates.size() - 1 - i;
            int end = Math.min(newest + lookback, stored.size());
            List<Day> days = stored.subList(newest, end);
            Map<Rank, Integer> countable =
                    RankBuffer.countable(storedDates.subList(newest, end), firstHeld);
            if (i == 0 && firstDay) {
                // Still the day the rank started: setting up takes several steps, so the rank
                // follows today's numbers at once, the way the buffer treats a first rank (no
                // held rank). The one "started" row moves with it; nothing else is written.
                Optional<Rank> today = RankBuffer.next(Optional.empty(), days, rules, countable);
                if (today.isEmpty()) {
                    ranks.clearStart(householdId);
                    started = false;
                } else if (!today.equals(held)) {
                    ranks.moveStart(householdId, today, date);
                }
                reached(firstHeld, today, date);
                held = today;
                continue;
            }
            Optional<Rank> next = RankBuffer.next(held, days, rules, countable);
            if (!started) {
                if (next.isEmpty()) {
                    // Nothing linked yet: the day is stored, but there is no rank to start at.
                    // The first day that meets Iron becomes the "started" row, at once.
                    continue;
                }
                record(householdId, date, next, Change.STARTED, false);
            } else if (isAbove(next, held)) {
                // Asked before the row is added, so earning a rank the first time isn't one.
                boolean comeback = ranks.heldBefore(householdId, next.orElseThrow());
                record(householdId, date, next, Change.EARNED, comeback);
            } else if (!next.equals(held)) {
                record(householdId, date, next, Change.DROPPED, false);
            }
            reached(firstHeld, next, date);
            started = true;
            held = next;
        }
    }

    /**
     * Notes the day each rank up to {@code rank} was first held, the way {@link
     * RankRepository#firstHeld} would read it back. A rank already in the map keeps its earlier
     * date: re-earning a lost rank continues its old countdown rather than starting a new one.
     */
    private static void reached(
            Map<Rank, LocalDate> firstHeld, Optional<Rank> rank, LocalDate date) {
        if (rank.isEmpty()) {
            return;
        }
        for (Rank r : Rank.values()) {
            if (r.compareTo(rank.get()) > 0) {
                break;
            }
            // Like ??= in JS: set only when the key is missing.
            firstHeld.putIfAbsent(r, date);
        }
    }

    /**
     * Whether {@code date} is still the household-local day the rank started on: the rank began
     * that day and the "started" row is the only history there is.
     */
    private boolean isFirstDay(UUID householdId, State state, LocalDate date) {
        if (!state.since().equals(date)) {
            return false;
        }
        List<HistoryEntry> history = ranks.history(householdId, 2);
        return history.size() == 1
                && history.getFirst().change() == Change.STARTED
                && history.getFirst().date().equals(date);
    }

    private void record(
            UUID householdId,
            LocalDate date,
            Optional<Rank> rank,
            Change change,
            boolean comeback) {
        ranks.saveState(householdId, rank, date);
        ranks.addHistory(householdId, date, rank, change, comeback);
    }

    private LocalDate today(UUID householdId) {
        return LocalDate.now(clock.withZone(households.timeZone(householdId)));
    }

    /** No rank at all is below Iron. */
    private static boolean isAbove(Optional<Rank> next, Optional<Rank> held) {
        return next.isPresent() && (held.isEmpty() || next.get().compareTo(held.get()) > 0);
    }
}
