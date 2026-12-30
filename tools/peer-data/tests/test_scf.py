import math
from decimal import Decimal
from pathlib import Path

import pandas as pd
import pytest

from peerdata import rules, scf
from peerdata.groups import MIN_SHARE_SAMPLE
from peerdata.scf import Loan

FIXTURE = Path(__file__).parent / "fixtures/scf_small.csv"
RULES = rules.load(Path(__file__).parents[3] / "backend/src/main/resources/ranks/ranks.json")
NAN = float("nan")
# The item columns `load` adds, all zero: no debt, no assets, renting, didn't save.
ZERO_ITEMS = {
    "debt_card": 0.0,
    "debt_auto": 0.0,
    "debt_student": 0.0,
    "debt_mortgage": 0.0,
    "debt_other": 0.0,
    "debt_total": 0.0,
    "debt_to_income": 0.0,
    "payment_to_income": 0.0,
    "payment_over_40": False,
    "saved": False,
    "asset_cash": 0.0,
    "asset_retirement": 0.0,
    "asset_investments": 0.0,
    "home_equity": 0.0,
    "owner": False,
}


def household(hid, age=40, household_type="couple", per_implicate=None, **fields):
    """Five implicate rows of one household, weight 1. Unset fields pass nothing above Iron.

    `per_implicate` maps an implicate (1-5) to fields that differ in that implicate.
    """
    base = {
        "household": hid,
        "weight": 1.0,
        "age": age,
        "household_type": household_type,
        "liq": 0.0,
        "card_balance": 0.0,
        "card_rate": NAN,
        "loans": [],
        "gold_spending": 0.0,
        "fi_spending": 0.0,
        "investable": 0.0,
        "retirement": 0.0,
        **ZERO_ITEMS,
    }
    base.update(fields)
    rows = []
    for implicate in range(1, 6):
        row = dict(base, implicate=implicate)
        row.update((per_implicate or {}).get(implicate, {}))
        rows.append(row)
    return rows


def frame(*households):
    return pd.DataFrame([row for h in households for row in h])


def flags(**fields):
    """The stacked flags for implicate 1 of one household."""
    return scf.rank_flags(frame(household(1, **fields)), RULES).iloc[0].to_dict()


def met(**fields):
    """The ranks one household meets, lowest first."""
    return [rank for rank, ok in flags(**fields).items() if ok]


# Enough for Bronze to Gold, with no spending.
SAVED = {"liq": 1000.0}


def test_bronze_needs_liquid_threshold():
    assert not flags(liq=999.99)["bronze"]
    assert flags(liq=1000.0)["bronze"]


def test_silver_card_balance_missing_rate_fails():
    assert not flags(**SAVED, card_balance=500.0, card_rate=NAN)["silver"]


def test_silver_card_rate_edge():
    assert flags(**SAVED, card_balance=500.0, card_rate=8.0)["silver"]
    assert not flags(**SAVED, card_balance=500.0, card_rate=8.01)["silver"]
    assert flags(**SAVED, card_balance=0.0, card_rate=NAN)["silver"]


def test_silver_student_loan_without_rate_passes():
    assert flags(**SAVED, loans=[Loan(10000.0, NAN, "student")])["silver"]


def test_silver_other_loan_without_rate_fails():
    assert not flags(**SAVED, loans=[Loan(300.0, NAN, "other")])["silver"]


def test_silver_any_loan_over_max_apr_fails():
    assert not flags(**SAVED, loans=[Loan(8000.0, 8.5, "other")])["silver"]
    assert flags(**SAVED, loans=[Loan(5000.0, 8.0, "other")])["silver"]


def test_silver_leaves_mortgages_out():
    # Like the app (Dec 25, 2026): a mortgage over 8%, or with no rate, doesn't block Silver.
    assert flags(**SAVED, loans=[Loan(5000.0, 9.0, "mortgage")])["silver"]
    assert flags(**SAVED, loans=[Loan(5000.0, NAN, "mortgage")])["silver"]


def test_gold_uses_gold_spending():
    # 3 months of 48,000 a year is 12,000.
    assert flags(liq=12000.0, gold_spending=48000.0)["gold"]
    assert not flags(liq=11999.99, gold_spending=48000.0)["gold"]


def test_platinum_covered_low_rate_loan():
    # Gold's target is 12,000, so 17,000 leaves 5,000 to cover the loan.
    low = [Loan(5000.0, 4.0, "other")]
    assert flags(liq=17000.0, gold_spending=48000.0, loans=low)["platinum"]
    assert not flags(liq=16999.99, gold_spending=48000.0, loans=low)["platinum"]
    high = [Loan(5000.0, 6.0, "other")]
    assert not flags(liq=1_000_000.0, gold_spending=48000.0, loans=high)["platinum"]


def test_platinum_rate_at_cover_limit_fails():
    loans = [Loan(100.0, 5.0, "other")]
    assert not flags(liq=1_000_000.0, loans=loans)["platinum"]


def test_platinum_ignores_mortgages():
    loans = [Loan(300000.0, 6.5, "mortgage")]
    assert flags(liq=1000.0, loans=loans)["platinum"]


def test_platinum_student_loan_without_rate_is_covered_low_rate_debt():
    # Gold's target is 12,000, so 17,000 leaves 5,000 to cover the loan.
    loans = [Loan(5000.0, NAN, "student")]
    result = flags(liq=17000.0, gold_spending=48000.0, loans=loans)
    assert result["silver"]
    assert result["platinum"]
    assert not flags(liq=16999.99, gold_spending=48000.0, loans=loans)["platinum"]


def test_platinum_cover_counts_student_and_low_rate_loans_together():
    loans = [Loan(5000.0, NAN, "student"), Loan(3000.0, 4.0, "other")]
    assert flags(liq=20000.0, gold_spending=48000.0, loans=loans)["platinum"]
    assert not flags(liq=19999.99, gold_spending=48000.0, loans=loans)["platinum"]


def test_platinum_student_loan_with_rate_at_or_over_cover_limit_fails():
    assert not flags(liq=1_000_000.0, loans=[Loan(5000.0, 6.0, "student")])["platinum"]
    assert not flags(liq=1_000_000.0, loans=[Loan(5000.0, 5.0, "student")])["platinum"]


def test_platinum_other_loan_without_rate_fails():
    loans = [Loan(100.0, NAN, "other")]
    assert not flags(liq=1_000_000.0, loans=loans)["platinum"]


def test_platinum_carried_card_fails():
    result = flags(liq=1_000_000.0, card_balance=200.0, card_rate=3.0)
    assert result["silver"]
    assert not result["platinum"]


def test_diamond_to_legend_multiples():
    result = flags(**SAVED, fi_spending=40000.0, investable=1_000_000.0)
    assert all(result[r] for r in ("diamond", "master", "grandmaster", "legend"))
    short = flags(**SAVED, fi_spending=40000.0, investable=999_999.99)
    assert short["grandmaster"]
    assert not short["legend"]


def test_pre_tax_discount_applies_to_retirement():
    # 1,000,000 of it in retirement counts as 850,000.
    result = flags(**SAVED, fi_spending=40000.0, investable=1_000_000.0, retirement=1_000_000.0)
    assert result["grandmaster"]
    assert not result["legend"]


def test_nothing_to_count_is_not_diamond():
    assert not flags(liq=0.0, fi_spending=0.0, investable=0.0)["diamond"]


def test_ranks_stack():
    result = met(liq=1000.0, card_balance=500.0, card_rate=20.0, investable=10_000_000.0)
    assert result == ["bronze"]


def test_shares_average_implicates_and_count_households():
    # Every household meets Bronze in implicate 1 only.
    passing = {1: {"liq": 1000.0}}
    df = frame(*(household(h, per_implicate=passing) for h in range(MIN_SHARE_SAMPLE)))
    rows = {(r.age_band, r.household_type, r.rank): r for r in scf.share_rows(df, RULES, 2025)}
    bronze = rows[("35_44", "couple", "bronze")]
    assert bronze.share == pytest.approx(0.2)
    assert bronze.sample_size == MIN_SHARE_SAMPLE
    assert (bronze.source, bronze.survey_year, bronze.unit) == ("SCF", 2025, "household")
    assert rows[("35_44", "couple", "gold")].share == pytest.approx(0.2)
    assert rows[("35_44", "couple", "diamond")].share == 0


def test_shares_are_weighted():
    heavy = [household(h, weight=3.0, liq=1000.0) for h in range(50)]
    light = [household(h, weight=1.0) for h in range(50, 100)]
    rows = scf.share_rows(frame(*heavy, *light), RULES, 2025)
    bronze = next(
        r for r in rows if (r.age_band, r.household_type, r.rank) == ("all", "all", "bronze")
    )
    assert bronze.share == 0.75


def test_small_group_omitted():
    households = [household(h) for h in range(MIN_SHARE_SAMPLE - 1)]
    households.append(household(999, age=60))
    rows = scf.share_rows(frame(*households), RULES, 2025)
    groups = {(r.age_band, r.household_type) for r in rows}
    assert ("35_44", "couple") not in groups
    assert ("all", "all") in groups


def test_iron_not_emitted():
    rows = scf.share_rows(frame(*(household(h) for h in range(MIN_SHARE_SAMPLE))), RULES, 2025)
    assert {r.rank for r in rows} == set(scf.RANKS)
    assert "iron" not in scf.RANKS


def test_share_rounded_to_five_decimals():
    households = [household(h, liq=1000.0 if h == 0 else 0.0) for h in range(300)]
    rows = scf.share_rows(frame(*households), RULES, 2025)
    bronze = next(
        r for r in rows if (r.age_band, r.household_type, r.rank) == ("all", "all", "bronze")
    )
    assert bronze.share == 0.00333


def _by_household(df):
    return {h: sub.sort_values("implicate").iloc[0] for h, sub in df.groupby("household")}


def test_load_maps_the_extract():
    df = scf.load(FIXTURE)
    assert len(df) == 15
    assert sorted(df["implicate"].unique()) == [1, 2, 3, 4, 5]
    one = _by_household(df)[1]
    assert one["weight"] == 1001
    assert one["age"] == 40
    assert one["household_type"] == "couple"
    assert one["liq"] == 5000
    assert one["card_balance"] == 1000
    assert one["card_rate"] == pytest.approx(19.99)
    # 36,000 + 12 x 1,000 rent + 12 x (525 payments - 25 assumed card payment).
    assert one["gold_spending"] == pytest.approx(54000)
    assert one["fi_spending"] == pytest.approx(48000)
    # Cash, funds, stocks, and the 401(k); never life insurance or other financial assets.
    assert one["investable"] == pytest.approx(18000)
    assert one["retirement"] == 10000
    assert _same_loans(one["loans"], [Loan(8000.0, 6.5, "other"), Loan(20000.0, NAN, "student")])


def _same_loans(actual, expected):
    def key(loan):
        return (loan.kind, loan.balance, -1 if math.isnan(loan.rate) else loan.rate)

    return sorted(map(key, actual)) == sorted(map(key, expected))


def test_load_maps_loan_kinds_and_rate_codes():
    people = _by_household(scf.load(FIXTURE))
    two, three = people[2], people[3]
    assert two["household_type"] == "single_female"
    assert two["card_rate"] == 0.0
    assert _same_loans(
        two["loans"],
        [
            Loan(100000.0, 3.5, "mortgage"),
            Loan(5000.0, 8.0, "mortgage"),
            Loan(3000.0, 5.0, "other"),  # purpose 9: medical or education
        ],
    )
    # Rental equity: 200,000 - 50,000 + 10,000 non-residential, plus 20,000 cash.
    assert two["investable"] == pytest.approx(180000)
    assert two["fi_spending"] == pytest.approx(30000 + 12 * 1400)
    assert three["household_type"] == "single_male"
    assert math.isnan(three["card_rate"])
    assert _same_loans(three["loans"], [Loan(2000.0, 12.0, "other"), Loan(300.0, NAN, "other")])


def test_load_reads_the_public_files_collapsed_loan_purposes(tmp_path):
    # The public dataset collapses loan purposes (codebook, MASTER LOAN PURPOSE LIST): 1 is a
    # home purchase or vacation property (a mortgage), 7 business and investment (real estate
    # mixed with business), 9 medical or education, 10 personal and other. The detailed codes
    # (67, 78, 83) never appear in it.
    raw = pd.read_csv(FIXTURE)
    three = raw["YY1"] == 3
    raw.loc[three, ["X2723", "X2724", "X2710"]] = [40000, 450, 1]
    raw.loc[three, ["X2740", "X2741", "X2727"]] = [6000, 400, 9]
    raw.loc[three, ["X2823", "X2824", "X2810"]] = [9000, 700, 7]
    raw.to_csv(tmp_path / "scf.csv", index=False)
    loans = _by_household(scf.load(tmp_path / "scf.csv"))[3]["loans"]
    assert _same_loans(
        loans,
        [
            Loan(2000.0, 12.0, "other"),
            Loan(300.0, NAN, "other"),
            Loan(40000.0, 4.5, "mortgage"),
            Loan(6000.0, 4.0, "other"),
            Loan(9000.0, 7.0, "other"),
        ],
    )


def test_load_joins_the_full_dataset_on_y1(tmp_path):
    raw = pd.read_csv(FIXTURE)
    x_cols = [c for c in raw.columns if c.startswith("X")]
    summary = raw.drop(columns=x_cols)
    full = raw[["Y1", *x_cols]].sample(frac=1, random_state=1)
    full.columns = [c.lower() for c in full.columns]
    summary.to_csv(tmp_path / "summary.csv", index=False)
    full.to_csv(tmp_path / "full.csv", index=False)
    joined = scf.load(tmp_path / "summary.csv", tmp_path / "full.csv")
    expected = scf.load(FIXTURE)
    cols = ["household", "implicate", "card_rate", "gold_spending", "investable"]
    pd.testing.assert_frame_equal(
        joined.sort_values(["household", "implicate"])[cols].reset_index(drop=True),
        expected.sort_values(["household", "implicate"])[cols].reset_index(drop=True),
    )
    assert _same_loans(_by_household(joined)[2]["loans"], _by_household(expected)[2]["loans"])


def test_load_rejects_rows_missing_from_the_full_dataset(tmp_path):
    raw = pd.read_csv(FIXTURE)
    x_cols = [c for c in raw.columns if c.startswith("X")]
    raw.drop(columns=x_cols).to_csv(tmp_path / "summary.csv", index=False)
    raw[["Y1", *x_cols]].iloc[1:].to_csv(tmp_path / "full.csv", index=False)
    with pytest.raises(ValueError, match="Y1"):
        scf.load(tmp_path / "summary.csv", tmp_path / "full.csv")


def test_fixture_households_end_to_end():
    df = scf.load(FIXTURE)
    first = scf.rank_flags(df, RULES).groupby(df["household"]).first()
    met_by = {h: [r for r in scf.RANKS if first.loc[h, r]] for h in first.index}
    # The 19.99% card stops household 1 at Bronze; household 2's 5% education loan isn't under
    # Platinum's limit; household 3 has under 1,000 in savings.
    assert met_by == {1: ["bronze"], 2: ["bronze", "silver", "gold"], 3: []}


# --- Item rows: debts, ratios, saved, and assets ---


def items(df, cpi_factor=1.0, min_share=1, min_percentile=1):
    """`item_rows` keyed by (age_band, household_type, metric, item, percentile)."""
    rows = scf.item_rows(
        df, cpi_factor=cpi_factor, min_share=min_share, min_percentile=min_percentile
    )
    return {(r.age_band, r.household_type, r.metric, r.item, r.percentile): r for r in rows}


def everyone(found, metric, item=None, percentile=None):
    return found[("all", "all", metric, item, percentile)]


def test_holder_share_per_type():
    df = frame(*(household(h, debt_auto=12000.0 if h == 0 else 0.0) for h in range(4)))
    found = items(df)
    auto = everyone(found, "debt_holder_share", "auto")
    assert auto.share == 0.25
    assert (auto.source, auto.unit, auto.survey_year) == ("SCF", "household", 2025)
    assert (auto.value, auto.percentile, auto.sample_size) == (None, None, 4)
    assert everyone(found, "debt_holder_share", "card").share == 0
    assert {k[3] for k in found if k[2] == "debt_holder_share"} == {
        "card",
        "auto",
        "student",
        "mortgage",
        "other",
    }


def test_holder_median_among_holders_only():
    balances = [10000.0, 20000.0, 0.0, 0.0]
    df = frame(*(household(h, debt_auto=b) for h, b in enumerate(balances)))
    median = everyone(items(df), "debt_holder_median", "auto")
    assert median.value == Decimal("10000.00")
    assert (median.share, median.percentile, median.sample_size) == (None, None, 2)


def test_holder_median_needs_enough_holders():
    df = frame(*(household(h, debt_auto=5000.0 if h < 2 else 0.0) for h in range(4)))
    found = items(df, min_share=3)
    assert ("all", "all", "debt_holder_median", "auto", None) not in found
    assert everyone(found, "debt_holder_share", "auto").share == 0.5
    # No holders at all: a share of 0, never a median.
    assert ("all", "all", "debt_holder_median", "card", None) not in items(df)


def test_heloc_folds_into_mortgage(tmp_path):
    # The extract's MRTHEL is mortgages plus home equity lines on the home (the macro), so a
    # household whose only debt is a HELOC holds a mortgage, not other debt.
    raw = pd.read_csv(FIXTURE)
    three = raw["YY1"] == 3
    raw.loc[three, ["X1108", "X1103", "X1136"]] = [2000, 1, 0]
    raw.loc[three, ["MRTHEL", "OTHLOC", "DEBT", "HOUSES", "HOUSECL"]] = [2000, 0, 2000, 150000, 1]
    raw.to_csv(tmp_path / "scf.csv", index=False)
    df = scf.load(tmp_path / "scf.csv")
    found = items(df[df["household"] == 3])
    assert everyone(found, "debt_holder_share", "mortgage").share == 1
    assert everyone(found, "debt_holder_share", "other").share == 0
    assert everyone(found, "debt_holder_median", "mortgage").value == Decimal("2000.00")


def test_asset_percentiles_with_zeros():
    cash = [0.0] * 6 + [1000.0, 2000.0, 3000.0, 4000.0]
    df = frame(*(household(h, asset_cash=c) for h, c in enumerate(cash)))
    found = items(df)
    cuts = [everyone(found, "asset", "cash", p).value for p in range(1, 100)]
    assert cuts[:60] == [Decimal("0.00")] * 60
    assert cuts[60] == Decimal("1000.00")
    assert cuts[98] == Decimal("4000.00")
    assert everyone(found, "asset", "cash", 1).sample_size == 10
    # No owners here, so no home equity rows (see test_home_equity_owners_only).
    assert {k[3] for k in found if k[2] == "asset"} == {"cash", "retirement", "investments"}


def test_home_equity_owners_only():
    owners = [household(h, owner=True, home_equity=e) for h, e in [(0, 50000.0), (1, 100000.0)]]
    renters = [household(h) for h in range(2, 5)]
    found = items(frame(*owners, *renters))
    first = everyone(found, "asset", "home_equity", 1)
    assert first.value == Decimal("50000.00")
    assert first.sample_size == 2
    assert everyone(found, "asset", "home_equity", 99).value == Decimal("100000.00")
    assert everyone(found, "home_ownership").share == 0.4


def test_home_equity_needs_enough_owners():
    owners = [household(h, owner=True, home_equity=1.0) for h in range(2)]
    found = items(frame(*owners, *(household(h) for h in range(2, 5))), min_percentile=3)
    assert ("all", "all", "asset", "home_equity", 1) not in found
    assert ("all", "all", "asset", "cash", 1) in found


def test_ratio_stored_as_percent():
    df = frame(*(household(h, debt_to_income=0.35, payment_to_income=0.123) for h in range(3)))
    found = items(df, cpi_factor=2.0)
    assert everyone(found, "debt_to_income", None, 50).value == Decimal("35.00")
    assert everyone(found, "payment_to_income", None, 50).value == Decimal("12.30")


def test_dollar_values_adjusted_for_inflation():
    df = frame(*(household(h, debt_total=1000.0, asset_retirement=1000.0) for h in range(3)))
    found = items(df, cpi_factor=1.05)
    assert everyone(found, "debt_total", None, 50).value == Decimal("1050.00")
    assert everyone(found, "asset", "retirement", 50).value == Decimal("1050.00")


def test_payment_over_40_and_saved_shares():
    df = frame(
        household(0, payment_over_40=True, saved=True),
        household(1, saved=True),
        household(2, saved=True),
        household(3),
    )
    found = items(df)
    assert everyone(found, "payment_over_40_share").share == 0.25
    assert everyone(found, "saved_share").share == 0.75
    assert everyone(found, "saved_share").item is None


def test_implicates_averaged():
    differs = {1: {"saved": True}, 2: {"saved": True}}
    held = {1: {"debt_card": 100.0}, 3: {"debt_card": 300.0}}
    df = frame(
        *(household(h, per_implicate=differs) for h in range(2)),
        *(household(h, per_implicate=held) for h in range(2, 4)),
    )
    found = items(df)
    assert everyone(found, "saved_share").share == pytest.approx(0.2)
    assert everyone(found, "debt_holder_share", "card").share == pytest.approx(0.2)
    # Distinct households, not household-implicate rows.
    assert everyone(found, "saved_share").sample_size == 4
    assert everyone(found, "debt_holder_median", "card").sample_size == 2


def test_item_shares_rounded_to_five_decimals():
    df = frame(*(household(h, saved=h == 0) for h in range(300)))
    assert everyone(items(df), "saved_share").share == 0.00333


def test_small_group_has_no_item_rows():
    df = frame(*(household(h) for h in range(3)), household(9, age=60))
    found = items(df, min_share=4, min_percentile=4)
    assert {(k[0], k[1]) for k in found} == {("all", "all")}


def test_load_maps_debts_assets_and_ratios():
    people = _by_household(scf.load(FIXTURE))
    one, two, three = people[1], people[2], people[3]
    assert (one["debt_card"], one["debt_auto"], one["debt_student"]) == (1000, 8000, 20000)
    assert (one["debt_mortgage"], one["debt_other"], one["debt_total"]) == (0, 0, 29000)
    # Mortgage with its HELOC; other = rental mortgage (RESDBT) + other installment loan.
    assert (two["debt_mortgage"], two["debt_other"]) == (105000, 53000)
    assert three["debt_other"] == 2300  # a line of credit not secured by the home
    assert one["debt_to_income"] == pytest.approx(0.29)
    assert one["payment_to_income"] == pytest.approx(0.063)
    assert (bool(one["payment_over_40"]), bool(two["payment_over_40"])) == (False, True)
    assert (bool(one["saved"]), bool(two["saved"])) == (True, False)
    assert one["asset_cash"] == 5000
    assert one["asset_retirement"] == 10000
    assert one["asset_investments"] == 3000  # funds + stocks
    assert (bool(one["owner"]), bool(two["owner"])) == (False, True)
    assert two["home_equity"] == 300000 - 105000


def test_share_rows_count_households_in_all_five_implicates():
    # Household 0 holds Bronze in all five implicates, household 1 in four, the rest in none.
    four = {5: {"liq": 0.0}}
    df = frame(
        household(0, liq=1000.0),
        household(1, liq=1000.0, per_implicate=four),
        *(household(h) for h in range(2, 6)),
    )
    rows = {r.rank: r for r in scf.share_rows(df, RULES, 2025, min_sample=1)}
    assert rows["bronze"].households == 1
    assert rows["bronze"].sample_size == 6
    assert rows["diamond"].households == 0


def test_a_household_with_fewer_than_five_implicates_does_not_count():
    df = frame(household(0, liq=1000.0))
    df = df[df["implicate"] != 5]
    rows = {r.rank: r for r in scf.share_rows(df, RULES, 2025, min_sample=1)}
    assert rows["bronze"].households == 0


def test_months_and_years_saved_use_the_flags_inputs():
    df = frame(
        household(
            0,
            liq=6000.0,
            gold_spending=12000.0,
            fi_spending=40000.0,
            investable=100_000.0,
            retirement=40_000.0,
        ),
        household(1, liq=6000.0),
    )
    first = df["household"] == 0
    assert scf.months_saved(df)[first].tolist() == [6.0] * 5
    # (100,000 - 0.15 * 40,000) / 40,000 = 2.35
    assert scf.years_saved(df, RULES)[first].tolist() == pytest.approx([2.35] * 5)
    # No spending: zero, not infinity.
    assert scf.months_saved(df)[~first].tolist() == [0.0] * 5
    assert scf.years_saved(df, RULES)[~first].tolist() == [0.0] * 5


def depth(df, min_sample=1):
    return scf.depth_rows(df, RULES, 2025, min_sample=min_sample)


def steps(found, rank, band="all", kind="all"):
    return {
        r.value: r for r in found if (r.rank, r.age_band, r.household_type) == (rank, band, kind)
    }


def test_depth_rows_steps():
    found = depth(frame(household(0)))
    assert sorted(steps(found, "gold")) == list(range(3, 37))
    assert sorted(steps(found, "diamond")) == list(range(1, 101))
    assert sorted(steps(found, "master")) == list(range(3, 101))
    assert sorted(steps(found, "grandmaster")) == list(range(10, 101))
    assert sorted(steps(found, "legend")) == list(range(25, 101))
    assert {r.rank for r in found} == {"gold", *scf.SCALED_TO_SPENDING}
    row = steps(found, "gold")[3]
    assert (row.survey_year, row.age_band, row.household_type) == (2025, "all", "all")
    assert (row.share, row.households, row.sample_size) == (0, 0, 1)


def test_depth_counts_months_and_years_saved():
    saved = {"liq": 12000.0, "gold_spending": 12000.0}  # 12 months
    rich = {"fi_spending": 40000.0, "investable": 1_200_000.0}  # 30 years
    df = frame(household(0, **saved, **rich), household(1, **saved), household(2), household(3))
    found = depth(df)
    gold = steps(found, "gold")
    assert (gold[12].share, gold[12].households) == (0.5, 2)
    assert (gold[13].share, gold[13].households) == (0, 0)
    legend = steps(found, "legend")
    assert (legend[30].share, legend[30].households) == (0.25, 1)
    assert (legend[31].share, legend[31].households) == (0, 0)


def test_depth_counts_a_household_only_if_it_reaches_the_step_in_all_five_implicates():
    shallow = {5: {"liq": 3000.0}}  # 3 months in one implicate, 12 in the rest
    df = frame(household(0, liq=12000.0, gold_spending=12000.0, per_implicate=shallow))
    gold = steps(depth(df), "gold")
    assert (gold[3].share, gold[3].households) == (1, 1)
    assert gold[4].share == pytest.approx(0.8)
    assert gold[4].households == 0


def test_depth_is_stacked():
    # 200 years saved, but a card over the max APR keeps this household at Bronze.
    df = frame(
        household(
            0,
            liq=1000.0,
            card_balance=500.0,
            card_rate=20.0,
            fi_spending=40000.0,
            investable=8_000_000.0,
        )
    )
    legend = steps(depth(df), "legend")
    assert all(r.share == 0 and r.households == 0 for r in legend.values())


def test_depth_shares_fall_as_steps_rise():
    df = frame(
        *(
            household(h, liq=1000.0 * (h + 1), gold_spending=12000.0, fi_spending=1000.0)
            for h in range(10)
        )
    )
    gold = steps(depth(df), "gold")
    shares = [gold[m].share for m in range(3, 37)]
    assert shares == sorted(shares, reverse=True)
    assert shares[0] > shares[-1]


def test_depth_skips_small_groups():
    households = [household(h) for h in range(4)] + [household(99, age=60)]
    found = depth(frame(*households), min_sample=5)
    assert {(r.age_band, r.household_type) for r in found} == {("all", "all")}


def test_a_household_exactly_on_a_step_reaches_it():
    # 2000 / (1600 / 12) is 14.999999999999998 in floats but exactly 15 months.
    df = frame(household(0, liq=2000.0, gold_spending=1600.0))
    gold = steps(depth(df), "gold")
    assert (gold[15].share, gold[15].households) == (1, 1)


def test_depth_with_all_zero_weights_raises():
    df = frame(household(0, weight=0.0))
    with pytest.raises(ValueError):
        depth(df)


def test_depth_is_weighted():
    saved = {"liq": 12000.0, "gold_spending": 12000.0}
    df = frame(household(0, weight=3.0, **saved), household(1, weight=1.0))
    gold = steps(depth(df), "gold")
    assert gold[12].share == 0.75
    assert gold[12].households == 1


def savings(df, **kw):
    kw.setdefault("min_sample", 1)
    return scf.savings_rows(df, RULES, 2025, **kw)


def savings_steps(rows, rank, unit):
    return {
        r.value: r
        for r in rows
        if (r.rank, r.unit_saved, r.age_band, r.household_type) == (rank, unit, "all", "all")
    }


def test_savings_rows_steps():
    found = savings(frame(household(0)))  # Silver: no debt, nothing saved
    # Only ranks at or above the household's have anyone at them or lower.
    assert {(r.rank, r.unit_saved) for r in found} == {
        *((rank, "months") for rank in ("iron", "bronze", "silver", "gold")),
        *(
            (rank, "years")
            for rank in (
                "iron",
                "bronze",
                "silver",
                "gold",
                "platinum",
                "diamond",
                "master",
                "grandmaster",
            )
        ),
    }
    assert sorted(savings_steps(found, "silver", "years")) == list(range(1, 101))
    assert sorted(savings_steps(found, "silver", "months")) == list(range(1, 37))


def test_savings_count_only_households_at_the_rank_or_lower():
    rich = {"fi_spending": 40000.0, "investable": 240_000.0}  # 6 years
    short = {"liq": 1000.0, "gold_spending": 12000.0}  # Silver, short of Gold
    card = {"card_balance": 500.0, "card_rate": 20.0}  # Bronze only
    df = frame(
        household(0, **rich, **short),
        household(1, **rich, **short, **card),
        household(2, fi_spending=40000.0, **short),  # Silver, nothing saved
        household(3, fi_spending=40000.0, **short),
        household(4, **rich, liq=12000.0, gold_spending=12000.0),  # above Silver: never counted
    )
    found = savings(df)

    def at(rank, value):
        row = savings_steps(found, rank, "years")[value]
        return row.share, row.households, row.sample_size

    assert at("silver", 6) == (0.5, 2, 4)
    assert at("silver", 7) == (0, 0, 4)
    assert at("bronze", 6) == (1, 1, 1)
    assert at("grandmaster", 6) == (0.6, 3, 5)


def test_savings_skip_small_groups():
    # Four households, but only one at Bronze or lower.
    card = {"liq": 1000.0, "card_balance": 500.0, "card_rate": 20.0}
    df = frame(
        household(0, **card), *(household(h, liq=1000.0, gold_spending=12000.0) for h in (1, 2, 3))
    )
    ranks = {r.rank for r in savings(df, min_sample=2)}
    assert "silver" in ranks
    assert "bronze" not in ranks
