import math
from pathlib import Path

import pandas as pd
import pytest

from peerdata import rules, scf
from peerdata.groups import MIN_SHARE_SAMPLE
from peerdata.scf import Loan

FIXTURE = Path(__file__).parent / "fixtures/scf_small.csv"
RULES = rules.load(Path(__file__).parents[3] / "backend/src/main/resources/ranks/ranks.json")
NAN = float("nan")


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
    assert not flags(**SAVED, loans=[Loan(5000.0, 9.0, "mortgage")])["silver"]
    assert flags(**SAVED, loans=[Loan(5000.0, 8.0, "other")])["silver"]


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
