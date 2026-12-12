package com.rankedfinance.demo;

import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.accounts.ValuationSource;
import com.rankedfinance.demo.DemoData.Account;
import com.rankedfinance.demo.DemoData.Flow;
import com.rankedfinance.demo.DemoData.Transaction;
import com.rankedfinance.ranks.Rank;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * A made-up person with years of history, for trying the app at full size. Pure and deterministic:
 * the same seed, date, and length always give the same data. No Spring, no database, and no clock;
 * {@code today} is passed in.
 *
 * <p>The story: paid every two weeks; rents until buying a home in 2022 (the high-yield savings
 * pays the down payment); pays Card A in full every month; moved an old 24.99% card's balance to
 * Card B at 0% in 2021, closed the old card, and pays Card B down; took a 4.9% car loan in 2023.
 * Investments (including an old employer's 401(k), rolled over into an IRA) follow a seeded random
 * walk with monthly contributions.
 *
 * <p>The rank story, over the ten years before {@code today}: Rainy Day Savings (the emergency
 * fund) starts under $1,000, so the person begins at Iron; a fixed transfer every month takes it
 * past $1,000 within the first year (Bronze); the balance transfer clears the only high-interest
 * debt (Silver); and by {@code today} the fund holds about 85% of three months' spending, so Gold
 * is close but never reached. A shorter history opens with what the earlier transfers had already
 * put in.
 *
 * <p>Merchant names are chosen to hit the starter rules. Transfers between the person's own
 * accounts (savings, the high-yield sweep, the balance transfer) land in Transfers by the generic
 * transfer rules and wait in Review as possible transfers; only the closing-funds wire has no rule,
 * so it lands in Uncategorized.
 */
public final class DemoPersona {

    static final LocalDate PAYDAY_ANCHOR = LocalDate.of(2016, 1, 1); // a Friday
    static final LocalDate CRYPTO_OPENED = LocalDate.of(2018, 1, 15);
    static final LocalDate OLD_CARD_LAST_PURCHASES = LocalDate.of(2021, 1, 1);
    static final LocalDate BALANCE_TRANSFER = LocalDate.of(2021, 2, 10);
    static final LocalDate OLD_CARD_CLOSED = LocalDate.of(2021, 3, 1);
    static final LocalDate MORTGAGE_OPENED = LocalDate.of(2022, 4, 15);
    static final LocalDate DOWN_PAYMENT = MORTGAGE_OPENED.minusDays(5);
    static final LocalDate CAR_LOAN_OPENED = LocalDate.of(2023, 8, 20);

    static final BigDecimal PAYCHECK = money("4600.00");
    static final BigDecimal RENT = money("1650.00");
    static final BigDecimal MORTGAGE_PRINCIPAL = money("385000.00");
    static final BigDecimal MORTGAGE_PAYMENT = money("2150.00");
    static final BigDecimal CAR_LOAN_PRINCIPAL = money("24000.00");
    static final BigDecimal CAR_PAYMENT = money("452.18");
    static final BigDecimal OLD_CARD_BALANCE = money("9600.00");
    static final BigDecimal CARD_B_EXTRA = money("120.00");
    static final BigDecimal K401_CONTRIBUTION = money("1250.00");

    /** How far back the rank story starts, however short the generated history is. */
    static final int STORY_YEARS = 10;

    // Tuned together: ten years of transfers bring the fund from under Bronze's $1,000 to about
    // 85% of Gold's target (three months of this person's spending).
    static final BigDecimal SAVINGS_AT_STORY_START = money("250.00");
    static final BigDecimal TO_SAVINGS = money("185.00");
    static final int SAVINGS_TRANSFER_DAY = 26;

    // The home is typed in at its purchase price plus some; the car is worth a little more than
    // the loan when bought and falls in a straight line to its value today.
    static final BigDecimal HOME_START_VALUE = money("405000.00");
    static final BigDecimal HOME_GROWTH_PER_YEAR = new BigDecimal("0.01");
    static final BigDecimal CAR_VALUE_ABOVE_LOAN = money("3000.00");
    static final BigDecimal CAR_VALUE_TODAY = money("18000.00");

    private DemoPersona() {}

    public static DemoData generate(long seed, LocalDate today, int years) {
        return new Simulation(seed, today, years).run();
    }

    private static BigDecimal money(String value) {
        return new BigDecimal(value);
    }

    private record Spec(
            String key,
            String name,
            String institution,
            String mask,
            AccountKind kind,
            BigDecimal apr,
            boolean hidden,
            LocalDate openedOn,
            LocalDate closedOn,
            DebtType debtType,
            boolean paysInFull,
            boolean emergencyFund,
            BigDecimal monthlyContribution) {}

    // Institutions are made up; masks are made-up 4-digit strings.
    private static final List<Spec> SPECS =
            List.of(
                    cash("checking", "Everyday Checking", "Harbor Credit Union", "4821", false),
                    // The one account marked as the emergency fund; the high-yield account isn't.
                    cash("savings", "Rainy Day Savings", "Harbor Credit Union", "4822", true),
                    cash("hysa", "High-Yield Savings", "Northwind Bank", "7310", false),
                    // Paid in full every month, so its 21.99% never makes it debt.
                    card("cardA", "Rewards Card", "Northwind Bank", "9014", "21.990", true, null),
                    card(
                            "cardB",
                            "Balance Card",
                            "Harbor Credit Union",
                            "3307",
                            "0.000",
                            false,
                            null),
                    card(
                            "oldCard",
                            "Cashback Card",
                            "Summit Card Services",
                            "5562",
                            "24.990",
                            false,
                            OLD_CARD_CLOSED),
                    loan(
                            "carLoan",
                            "Car Loan",
                            "Harbor Credit Union",
                            "6608",
                            "4.900",
                            DebtType.AUTO,
                            CAR_LOAN_OPENED),
                    loan(
                            "mortgage",
                            "Mortgage",
                            "Keystone Home Lending",
                            "1145",
                            "5.250",
                            DebtType.MORTGAGE,
                            MORTGAGE_OPENED),
                    // The 401(k) money comes out of the paycheck before it is paid, so no
                    // transaction shows it: the account carries the monthly amount instead.
                    invest(
                            "k401",
                            "401(k)",
                            "Evergreen Retirement",
                            "2290",
                            AccountKind.RETIREMENT,
                            null,
                            K401_CONTRIBUTION),
                    invest(
                            "roth",
                            "Roth IRA",
                            "Brightline Investing",
                            "7781",
                            AccountKind.RETIREMENT,
                            null,
                            null),
                    invest(
                            "rolloverIra",
                            "Rollover IRA",
                            "Evergreen Retirement",
                            "2291",
                            AccountKind.RETIREMENT,
                            null,
                            null),
                    invest(
                            "brokerage",
                            "Brokerage",
                            "Brightline Investing",
                            "7782",
                            AccountKind.INVESTMENT,
                            null,
                            null),
                    invest(
                            "hsa",
                            "HSA",
                            "Clearwater Health Bank",
                            "4409",
                            AccountKind.HSA,
                            null,
                            null),
                    invest(
                            "crypto",
                            "Crypto Wallet",
                            "Coinfield Exchange",
                            "0057",
                            AccountKind.CRYPTO,
                            CRYPTO_OPENED,
                            null),
                    new Spec(
                            "oldSavings",
                            "Old Savings",
                            "Lakeside Savings Bank",
                            "1203",
                            AccountKind.CASH,
                            null,
                            true,
                            null,
                            null,
                            null,
                            false,
                            false,
                            null));

    private static Spec cash(
            String key, String name, String institution, String mask, boolean emergencyFund) {
        return new Spec(
                key,
                name,
                institution,
                mask,
                AccountKind.CASH,
                null,
                false,
                null,
                null,
                null,
                false,
                emergencyFund,
                null);
    }

    private static Spec card(
            String key,
            String name,
            String institution,
            String mask,
            String apr,
            boolean paysInFull,
            LocalDate closedOn) {
        return new Spec(
                key,
                name,
                institution,
                mask,
                AccountKind.DEBT,
                new BigDecimal(apr),
                false,
                null,
                closedOn,
                DebtType.CARD,
                paysInFull,
                false,
                null);
    }

    private static Spec loan(
            String key,
            String name,
            String institution,
            String mask,
            String apr,
            DebtType debtType,
            LocalDate openedOn) {
        return new Spec(
                key,
                name,
                institution,
                mask,
                AccountKind.DEBT,
                new BigDecimal(apr),
                false,
                openedOn,
                null,
                debtType,
                false,
                false,
                null);
    }

    private static Spec invest(
            String key,
            String name,
            String institution,
            String mask,
            AccountKind kind,
            LocalDate openedOn,
            BigDecimal monthlyContribution) {
        return new Spec(
                key,
                name,
                institution,
                mask,
                kind,
                null,
                false,
                openedOn,
                null,
                null,
                false,
                false,
                monthlyContribution);
    }

    /** A merchant everyday purchases can come from; amounts are in cents. */
    private record Merchant(String name, int weight, int minCents, int maxCents) {}

    private static final List<Merchant> MERCHANTS =
            List.of(
                    new Merchant("Starbucks", 16, 350, 650),
                    new Merchant("Tim Hortons", 10, 300, 550),
                    new Merchant("Blue Bottle Coffee", 9, 450, 750),
                    new Merchant("Chipotle", 5, 900, 1800),
                    new Merchant("McDonald's", 5, 700, 1500),
                    new Merchant("DoorDash", 4, 1500, 3500),
                    new Merchant("Uber Eats", 4, 1400, 3200),
                    new Merchant("Kroger", 3, 1200, 6000),
                    new Merchant("Trader Joe's", 3, 1000, 5000),
                    new Merchant("Whole Foods Market", 2, 1200, 5500),
                    new Merchant("Costco", 2, 3000, 9000),
                    new Merchant("Aldi", 2, 1000, 4000),
                    new Merchant("Amazon", 9, 400, 3500),
                    new Merchant("Target", 6, 500, 3000),
                    new Merchant("Uber Trip", 7, 600, 1800),
                    new Merchant("Lyft", 5, 600, 1600),
                    new Merchant("Shell", 1, 2500, 5000),
                    new Merchant("Chevron", 1, 2500, 5000),
                    new Merchant("ExxonMobil", 1, 2500, 5000),
                    new Merchant("CVS Pharmacy", 3, 400, 1600),
                    new Merchant("Walgreens", 2, 400, 1600));

    private static final int MERCHANT_WEIGHT = MERCHANTS.stream().mapToInt(Merchant::weight).sum();

    private static final class Simulation {

        private final Random random;
        private final LocalDate today;
        private final LocalDate start;
        private final Map<String, Spec> specs = new LinkedHashMap<>();
        private final Map<String, BigDecimal> balance = new LinkedHashMap<>();
        private final Map<String, BigDecimal> opening = new LinkedHashMap<>();
        private final Map<String, TreeMap<LocalDate, BigDecimal>> daily = new LinkedHashMap<>();
        private final List<Transaction> transactions = new ArrayList<>();

        // What each card owes on purpose (the old card's balance, then Card B's balance
        // transfer); everything above it is the month's statement, paid in full.
        private final Map<String, BigDecimal> carried = new LinkedHashMap<>();
        private final Map<String, BigDecimal> statement = new LinkedHashMap<>();
        private int refundDay;

        Simulation(long seed, LocalDate today, int years) {
            this.random = new Random(seed);
            this.today = today;
            this.start = today.minusYears(years);
            for (Spec spec : SPECS) {
                specs.put(spec.key(), spec);
                daily.put(spec.key(), new TreeMap<>());
            }
        }

        DemoData run() {
            openingBalances();
            for (LocalDate d = start; !d.isAfter(today); d = d.plusDays(1)) {
                if (d.equals(start) || d.getDayOfMonth() == 1) {
                    newMonth();
                }
                day(d);
                investments(d);
                snapshot(d);
            }
            return result();
        }

        // --- opening balances -------------------------------------------------------------

        private void openingBalances() {
            open("checking", money("3000.00"));
            // What the monthly transfers had put in before this history starts (nothing, for the
            // full ten years).
            long earlier =
                    datesOnDay(
                            today.minusYears(STORY_YEARS).minusDays(1),
                            start,
                            SAVINGS_TRANSFER_DAY);
            open(
                    "savings",
                    SAVINGS_AT_STORY_START.add(TO_SAVINGS.multiply(BigDecimal.valueOf(earlier))));
            open("hysa", start.isBefore(DOWN_PAYMENT) ? money("20000.00") : money("15000.00"));
            open("oldSavings", money("3.00"));
            open("cardA", BigDecimal.ZERO.setScale(2));

            boolean beforeTransfer = start.isBefore(BALANCE_TRANSFER);
            BigDecimal oldCard = beforeTransfer ? OLD_CARD_BALANCE : BigDecimal.ZERO.setScale(2);
            open("oldCard", oldCard);
            carried.put("oldCard", oldCard);

            // Card B's extra payments made before the history starts.
            BigDecimal cardB = BigDecimal.ZERO.setScale(2);
            if (!beforeTransfer) {
                long paid = datesOnDay(BALANCE_TRANSFER, start, 20);
                cardB = OLD_CARD_BALANCE.subtract(CARD_B_EXTRA.multiply(BigDecimal.valueOf(paid)));
                cardB = cardB.max(BigDecimal.ZERO.setScale(2));
            }
            open("cardB", cardB);
            carried.put("cardB", cardB);
            carried.put("cardA", BigDecimal.ZERO.setScale(2));

            open("mortgage", loanOpening(MORTGAGE_PRINCIPAL, MORTGAGE_PAYMENT, MORTGAGE_OPENED, 1));
            open("carLoan", loanOpening(CAR_LOAN_PRINCIPAL, CAR_PAYMENT, CAR_LOAN_OPENED, 10));

            open("k401", money("35000.00"));
            open("roth", money("8000.00"));
            open("rolloverIra", money("22000.00"));
            open("brokerage", money("6000.00"));
            open("hsa", money("2000.00"));
            open("crypto", money("1500.00"));
        }

        private void open(String key, BigDecimal amount) {
            opening.put(key, amount);
            balance.put(key, amount);
        }

        /** The loan's balance when the history starts (or the principal, if it starts later). */
        private BigDecimal loanOpening(
                BigDecimal principal, BigDecimal payment, LocalDate opened, int paymentDay) {
            if (!opened.isBefore(start)) {
                return principal;
            }
            long paid = datesOnDay(opened.plusMonths(1), start, paymentDay);
            return principal
                    .subtract(payment.multiply(BigDecimal.valueOf(paid)))
                    .max(BigDecimal.ZERO.setScale(2));
        }

        /**
         * How many dates with this day of month fall strictly between {@code after} and {@code
         * before}.
         */
        private static long datesOnDay(LocalDate after, LocalDate before, int dayOfMonth) {
            long count = 0;
            for (YearMonth m = YearMonth.from(after);
                    !m.isAfter(YearMonth.from(before));
                    m = m.plusMonths(1)) {
                LocalDate d = m.atDay(dayOfMonth);
                if (d.isAfter(after) && d.isBefore(before)) {
                    count++;
                }
            }
            return count;
        }

        // --- each day ---------------------------------------------------------------------

        /** The first of each month (and the first day): each card's statement, and refund day. */
        private void newMonth() {
            for (String card : List.of("cardA", "cardB", "oldCard")) {
                statement.put(card, balance.get(card).subtract(carried.get(card)));
            }
            refundDay = 1 + random.nextInt(28);
        }

        private void day(LocalDate d) {
            int dom = d.getDayOfMonth();
            if (d.equals(BALANCE_TRANSFER)) {
                add(
                        "cardB",
                        d,
                        OLD_CARD_BALANCE.negate(),
                        "BALANCE TRANSFER FROM SUMMIT",
                        null,
                        Flow.TRANSFER);
                add(
                        "oldCard",
                        d,
                        OLD_CARD_BALANCE,
                        "BALANCE TRANSFER TO HARBOR",
                        null,
                        Flow.TRANSFER);
                carried.put("cardB", carried.get("cardB").add(OLD_CARD_BALANCE));
                carried.put("oldCard", BigDecimal.ZERO.setScale(2));
            }
            if (d.getDayOfWeek() == DayOfWeek.FRIDAY
                    && Math.floorMod(ChronoUnit.DAYS.between(PAYDAY_ANCHOR, d), 14) == 0) {
                add(
                        "checking",
                        d,
                        PAYCHECK,
                        "ACME PAYROLL DIRECT DEPOSIT",
                        "ACME PAYROLL",
                        Flow.INCOME);
            }
            if (dom == 1) {
                housing(d);
            }
            if (d.equals(DOWN_PAYMENT)) {
                BigDecimal down = floorToHundreds(balance.get("hysa").subtract(money("5000.00")));
                if (down.signum() > 0) {
                    add("hysa", d, down.negate(), "WIRE OUT CLOSING FUNDS", null, Flow.SPENDING);
                }
            }
            if (dom == 10 && d.isAfter(CAR_LOAN_OPENED.plusMonths(1))) {
                BigDecimal pay = CAR_PAYMENT.min(balance.get("carLoan"));
                if (pay.signum() > 0) {
                    add("checking", d, pay.negate(), "HARBOR AUTO LOAN PMT", null, Flow.SPENDING);
                    add("carLoan", d, pay, "AUTO LOAN PAYMENT RECEIVED", null, Flow.TRANSFER);
                }
            }
            bills(d, dom);
            if (dom == 19) {
                topUpForCardPayments(d);
            }
            if (dom == 20) {
                cardPayments(d);
            }
            if (dom == SAVINGS_TRANSFER_DAY) {
                add("checking", d, TO_SAVINGS.negate(), "TRANSFER TO SAVINGS", null, Flow.TRANSFER);
                add("savings", d, TO_SAVINGS, "TRANSFER FROM CHECKING", null, Flow.TRANSFER);
            }
            if (dom == 27) {
                sweep(d);
            }
            if (dom == refundDay) {
                Merchant m = random.nextBoolean() ? merchant("Amazon") : merchant("Target");
                add(
                        "cardA",
                        d,
                        cents(1000, 6000),
                        m.name().toUpperCase(Locale.ROOT) + " REFUND",
                        m.name(),
                        Flow.SPENDING);
            }
            purchases(d);
        }

        private void housing(LocalDate d) {
            if (d.isBefore(MORTGAGE_OPENED)) {
                add(
                        "checking",
                        d,
                        RENT.negate(),
                        "MAPLE STREET APARTMENTS RENT",
                        null,
                        Flow.SPENDING);
            } else if (d.isAfter(MORTGAGE_OPENED.plusMonths(1))) {
                BigDecimal pay = MORTGAGE_PAYMENT.min(balance.get("mortgage"));
                if (pay.signum() > 0) {
                    add(
                            "checking",
                            d,
                            pay.negate(),
                            "KEYSTONE HOME MTG PAYMENT",
                            null,
                            Flow.SPENDING);
                    // The receiving side hits the same rule, so it becomes a payment received.
                    add("mortgage", d, pay, "HOME MTG PAYMENT RECEIVED", null, Flow.TRANSFER);
                }
            }
        }

        private void bills(LocalDate d, int dom) {
            switch (dom) {
                case 2 ->
                        add(
                                "cardA",
                                d,
                                money("-24.99"),
                                "PLANET FITNESS CLUB FEES",
                                "Planet Fitness",
                                Flow.SPENDING);
                case 3 ->
                        add(
                                "cardA",
                                d,
                                money("-128.40"),
                                "GEICO AUTO INSURANCE",
                                "GEICO",
                                Flow.SPENDING);
                case 5 ->
                        add(
                                "checking",
                                d,
                                cents(7000, 16000).negate(),
                                "DUKE ENERGY BILL PAY",
                                "Duke Energy",
                                Flow.SPENDING);
                case 7 -> add("cardA", d, money("-15.49"), "NETFLIX.COM", "Netflix", Flow.SPENDING);
                case 12 ->
                        add(
                                "checking",
                                d,
                                money("-79.99"),
                                "XFINITY INTERNET",
                                "Xfinity",
                                Flow.SPENDING);
                case 14 ->
                        add("cardA", d, money("-10.99"), "SPOTIFY USA", "Spotify", Flow.SPENDING);
                case 18 ->
                        add(
                                "checking",
                                d,
                                money("-65.00"),
                                "VERIZON WIRELESS",
                                "Verizon",
                                Flow.SPENDING);
                case 22 -> add("cardA", d, money("-7.99"), "HULU", "Hulu", Flow.SPENDING);
                default -> {}
            }
        }

        /** Each card's statement paid in full from checking; Card B also pays down its transfer. */
        private void cardPayments(LocalDate d) {
            payCard(d, "cardA", "NORTHWIND CARD AUTOPAY", BigDecimal.ZERO);
            BigDecimal extra = CARD_B_EXTRA.min(carried.get("cardB"));
            carried.put("cardB", carried.get("cardB").subtract(extra));
            payCard(d, "cardB", "HARBOR CARD AUTOPAY", extra);
            if (d.isBefore(OLD_CARD_CLOSED)) {
                payCard(d, "oldCard", "SUMMIT CARD AUTOPAY", BigDecimal.ZERO);
            }
        }

        private void payCard(LocalDate d, String card, String description, BigDecimal extra) {
            BigDecimal pay = statement.get(card).max(BigDecimal.ZERO).add(extra);
            statement.put(card, BigDecimal.ZERO.setScale(2));
            if (pay.signum() > 0) {
                add("checking", d, pay.negate(), description, null, Flow.TRANSFER);
                add(card, d, pay, "AUTOPAY PAYMENT RECEIVED", null, Flow.TRANSFER);
            }
        }

        /** The day before card payments, moves enough from the HYSA to keep $1,500 in checking. */
        private void topUpForCardPayments(LocalDate d) {
            BigDecimal due = BigDecimal.ZERO;
            for (String card : List.of("cardA", "cardB", "oldCard")) {
                due = due.add(statement.get(card).max(BigDecimal.ZERO));
            }
            BigDecimal need =
                    due.add(CARD_B_EXTRA).add(money("1500.00")).subtract(balance.get("checking"));
            if (need.signum() <= 0) {
                return;
            }
            BigDecimal amount = floorToHundreds(need).add(money("500.00"));
            if (balance.get("hysa").compareTo(amount) >= 0) {
                add("hysa", d, amount.negate(), "ONLINE TRANSFER TO CHECKING", null, Flow.TRANSFER);
                add("checking", d, amount, "ONLINE TRANSFER FROM HIGH YIELD", null, Flow.TRANSFER);
            }
        }

        /** Keeps checking between about $1,500 and $6,000 by moving money to or from the HYSA. */
        private void sweep(LocalDate d) {
            BigDecimal checking = balance.get("checking");
            if (checking.compareTo(money("6000.00")) > 0) {
                BigDecimal amount = floorToHundreds(checking.subtract(money("3500.00")));
                add(
                        "checking",
                        d,
                        amount.negate(),
                        "ONLINE TRANSFER TO HIGH YIELD",
                        null,
                        Flow.TRANSFER);
                add("hysa", d, amount, "ONLINE TRANSFER FROM CHECKING", null, Flow.TRANSFER);
            } else if (checking.compareTo(money("1500.00")) < 0
                    && balance.get("hysa").compareTo(money("2000.00")) >= 0) {
                add(
                        "hysa",
                        d,
                        money("-2000.00"),
                        "ONLINE TRANSFER TO CHECKING",
                        null,
                        Flow.TRANSFER);
                add(
                        "checking",
                        d,
                        money("2000.00"),
                        "ONLINE TRANSFER FROM HIGH YIELD",
                        null,
                        Flow.TRANSFER);
            }
        }

        /** About 13 everyday purchases a day, mostly on the cards. */
        private void purchases(LocalDate d) {
            boolean oldCardOpen = d.isBefore(OLD_CARD_LAST_PURCHASES);
            int count = 11 + random.nextInt(5);
            for (int i = 0; i < count; i++) {
                Merchant m = pickMerchant();
                BigDecimal amount = cents(m.minCents(), m.maxCents()).negate();
                String description =
                        m.name().toUpperCase(Locale.ROOT) + " #" + (1000 + random.nextInt(9000));
                add(
                        pickPaymentAccount(oldCardOpen),
                        d,
                        amount,
                        description,
                        m.name(),
                        Flow.SPENDING);
            }
        }

        private String pickPaymentAccount(boolean oldCardOpen) {
            int r = random.nextInt(100);
            if (oldCardOpen) {
                return r < 60 ? "cardA" : r < 80 ? "oldCard" : r < 90 ? "cardB" : "checking";
            }
            return r < 70 ? "cardA" : r < 90 ? "cardB" : "checking";
        }

        private Merchant pickMerchant() {
            int r = random.nextInt(MERCHANT_WEIGHT);
            for (Merchant m : MERCHANTS) {
                r -= m.weight();
                if (r < 0) {
                    return m;
                }
            }
            throw new IllegalStateException("unreachable");
        }

        private static Merchant merchant(String name) {
            return MERCHANTS.stream().filter(m -> m.name().equals(name)).findFirst().orElseThrow();
        }

        private BigDecimal cents(int min, int max) {
            return BigDecimal.valueOf(min + random.nextInt(max - min + 1), 2);
        }

        private static BigDecimal floorToHundreds(BigDecimal amount) {
            return amount.divide(BigDecimal.valueOf(100), 0, RoundingMode.FLOOR)
                    .multiply(BigDecimal.valueOf(100))
                    .setScale(2);
        }

        private void add(
                String key,
                LocalDate date,
                BigDecimal amount,
                String description,
                String merchant,
                Flow flow) {
            BigDecimal current = balance.get(key);
            // Debts are positive amounts owed: money in (a payment) lowers what's owed.
            balance.put(
                    key,
                    specs.get(key).kind() == AccountKind.DEBT
                            ? current.subtract(amount)
                            : current.add(amount));
            transactions.add(new Transaction(key, null, date, amount, description, merchant, flow));
        }

        // --- investments ------------------------------------------------------------------

        /**
         * One day of a random walk per investment account, plus a contribution on the 15th. The
         * daily return is a rate, not money, so it's drawn as a double and applied with BigDecimal.
         */
        private void investments(LocalDate d) {
            step(d, "k401", 0.07, 0.009, K401_CONTRIBUTION);
            step(d, "roth", 0.07, 0.009, money("500.00"));
            // An old employer's 401(k), rolled over: it grows but gets no contributions.
            step(d, "rolloverIra", 0.07, 0.009, BigDecimal.ZERO);
            step(d, "brokerage", 0.07, 0.009, money("400.00"));
            step(d, "hsa", 0.05, 0.006, money("300.00"));
            step(d, "crypto", 0.30, 0.025, BigDecimal.ZERO);
        }

        private void step(
                LocalDate d,
                String key,
                double yearlyReturn,
                double dailyStdDev,
                BigDecimal monthly) {
            if (!isOpen(specs.get(key), d)) {
                return;
            }
            double rate = yearlyReturn / 365 + dailyStdDev * random.nextGaussian();
            BigDecimal next =
                    balance.get(key)
                            .multiply(BigDecimal.ONE.add(BigDecimal.valueOf(rate)))
                            .setScale(2, RoundingMode.HALF_EVEN);
            if (d.getDayOfMonth() == 15) {
                next = next.add(monthly);
            }
            balance.put(key, next.max(money("1.00")));
        }

        // --- balances ---------------------------------------------------------------------

        private boolean isOpen(Spec spec, LocalDate d) {
            return (spec.openedOn() == null || !d.isBefore(spec.openedOn()))
                    && (spec.closedOn() == null || !d.isAfter(spec.closedOn()));
        }

        private void snapshot(LocalDate d) {
            for (Spec spec : SPECS) {
                if (isOpen(spec, d)) {
                    daily.get(spec.key()).put(d, balance.get(spec.key()));
                }
            }
        }

        /**
         * A home or car: balances only, one per day from its purchase (or the history's first day)
         * to today. With {@code endValue} the value falls in a straight line to it; without, it
         * grows {@link #HOME_GROWTH_PER_YEAR} a year, a little each day.
         */
        private Account asset(
                String key,
                String name,
                AccountKind kind,
                ValuationSource source,
                String linkedLoanKey,
                LocalDate bought,
                BigDecimal startValue,
                BigDecimal endValue) {
            TreeMap<LocalDate, BigDecimal> balances = new TreeMap<>();
            long total = ChronoUnit.DAYS.between(bought, today);
            for (LocalDate d = bought.isBefore(start) ? start : bought;
                    !d.isAfter(today);
                    d = d.plusDays(1)) {
                BigDecimal elapsed = BigDecimal.valueOf(ChronoUnit.DAYS.between(bought, d));
                BigDecimal value;
                if (endValue != null) {
                    BigDecimal fall = startValue.subtract(endValue).multiply(elapsed);
                    value =
                            startValue.subtract(
                                    fall.divide(BigDecimal.valueOf(total), MathContext.DECIMAL64));
                } else {
                    BigDecimal growth =
                            startValue
                                    .multiply(HOME_GROWTH_PER_YEAR)
                                    .multiply(elapsed)
                                    .divide(BigDecimal.valueOf(365), MathContext.DECIMAL64);
                    value = startValue.add(growth);
                }
                balances.put(d, value.setScale(2, RoundingMode.HALF_EVEN));
            }
            return new Account(
                    key,
                    name,
                    null,
                    null,
                    kind,
                    null,
                    false,
                    null,
                    balances.firstEntry().getValue(),
                    Collections.unmodifiableNavigableMap(balances),
                    source,
                    linkedLoanKey,
                    null,
                    false,
                    false,
                    null);
        }

        private DemoData result() {
            List<Account> accounts = new ArrayList<>();
            for (Spec spec : SPECS) {
                accounts.add(
                        new Account(
                                spec.key(),
                                spec.name(),
                                spec.institution(),
                                spec.mask(),
                                spec.kind(),
                                spec.apr(),
                                spec.hidden(),
                                spec.closedOn(),
                                opening.get(spec.key()),
                                Collections.unmodifiableNavigableMap(daily.get(spec.key())),
                                null,
                                null,
                                spec.debtType(),
                                spec.paysInFull(),
                                spec.emergencyFund(),
                                spec.monthlyContribution()));
            }
            accounts.add(
                    asset(
                            "home",
                            "Home",
                            AccountKind.PROPERTY,
                            ValuationSource.MANUAL,
                            "mortgage",
                            MORTGAGE_OPENED,
                            HOME_START_VALUE,
                            null));
            accounts.add(
                    asset(
                            "car",
                            "Car",
                            AccountKind.OTHER_ASSET,
                            null,
                            null,
                            CAR_LOAN_OPENED,
                            CAR_LOAN_PRINCIPAL.add(CAR_VALUE_ABOVE_LOAN),
                            CAR_VALUE_TODAY));
            List<Transaction> numbered = new ArrayList<>(transactions.size());
            for (int i = 0; i < transactions.size(); i++) {
                Transaction t = transactions.get(i);
                numbered.add(
                        new Transaction(
                                t.accountKey(),
                                "demo-" + (i + 1),
                                t.date(),
                                t.amount(),
                                t.description(),
                                t.merchant(),
                                t.flow()));
            }
            List<DemoData.Goal> goals =
                    List.of(
                            new DemoData.Goal(
                                    "Move-out fund",
                                    new BigDecimal("6000.00"),
                                    today.plusMonths(10),
                                    Rank.GOLD));
            return new DemoData(accounts, numbered, goals);
        }
    }
}
