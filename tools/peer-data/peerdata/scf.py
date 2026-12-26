"""Per-rank shares and the debt, ratio, saved, and asset rows from the Survey of Consumer
Finances (SCF).

The variables and every approximation are in METHODS.md ("SCF: per-rank shares" and "SCF:
debts, assets, and ratios").
"""

import math
from collections.abc import Iterator
from dataclasses import dataclass
from decimal import ROUND_HALF_EVEN, Decimal
from pathlib import Path
from typing import NamedTuple

import numpy as np
import pandas as pd

from peerdata import groups, rows, stats
from peerdata.rows import ItemRow
from peerdata.rules import SCALED_TO_SPENDING, RankThresholds

SURVEY_YEAR = 2025
RANKS = ["bronze", "silver", "gold", "platinum", *SCALED_TO_SPENDING]
IMPLICATES = 5

# Depth steps: Gold counts months saved, the rest years. Each starts at its rule's value.
MAX_GOLD_MONTHS = 36
MAX_YEARS = 100
# The flags compare in cents but the measures divide floats: rounding keeps a household exactly
# on a step (2.9999999999999996 months) from missing it.
MEASURE_PLACES = 9

# The macro's assumed monthly card payment, as a share of the balance (CCPAY = .025 * CCBAL).
CARD_PAYMENT_SHARE = 0.025


class Loan(NamedTuple):
    """One debt with a balance. `rate` is percent, NaN when the survey asks none."""

    balance: float
    rate: float
    kind: str  # mortgage | student | other


_SUMMARY = [
    "YY1", "Y1", "WGT", "AGE", "HHSEX", "MARRIED", "LIQ", "CCBAL", "TPAY", "MORTPAY", "RENT",
    "TOTSPENDNH", "CDS", "NMMF", "STOCKS", "BOND", "SAVBND", "OTHMA", "RETQLIQ", "ORESRE",
    "RESDBT", "NNRESRE", "VEH_INST", "EDN_INST", "MRTHEL", "OTHLOC", "OTH_INST", "ODEBT",
    "DEBT", "DEBT2INC", "PIRTOTAL", "PIR40", "SAVED", "HOUSES", "HOUSECL",
]  # fmt: skip

DEBT_ITEMS = ["card", "auto", "student", "mortgage", "other"]
ASSET_ITEMS = ["cash", "retirement", "investments", "home_equity"]

# (balance, rate or None, kind). kind is a loan kind, or a column whose value decides it:
# ("heloc", flag) for lines of credit, ("purpose", code) for other installment loans.
_SLOTS = [
    ("X805", "X816", "mortgage"),
    ("X905", "X916", "mortgage"),
    ("X1005", "X1016", "mortgage"),
    ("X1108", "X1111", ("heloc", "X1103")),
    ("X1119", "X1122", ("heloc", "X1114")),
    ("X1130", "X1133", ("heloc", "X1125")),
    ("X1136", None, "other"),
    ("X1044", "X1045", "other"),
    ("X1215", "X1216", "other"),
    ("X1219", None, "other"),
    ("X2218", "X2219", "other"),
    ("X2318", "X2319", "other"),
    ("X2418", "X2419", "other"),
    ("X7169", "X7170", "other"),
    ("X2424", None, "other"),
    ("X2519", "X2520", "other"),
    ("X2619", "X2620", "other"),
    ("X2625", None, "other"),
    ("X7824", None, "student"),
    ("X7847", None, "student"),
    ("X7870", None, "student"),
    ("X7924", None, "student"),
    ("X7947", None, "student"),
    ("X7970", None, "student"),
    ("X7179", None, "student"),
    ("X2723", "X2724", ("purpose", "X2710")),
    ("X2740", "X2741", ("purpose", "X2727")),
    ("X2823", "X2824", ("purpose", "X2810")),
    ("X2840", "X2841", ("purpose", "X2827")),
    ("X2923", "X2924", ("purpose", "X2910")),
    ("X2940", "X2941", ("purpose", "X2927")),
    ("X7183", None, "other"),
]

# The public dataset collapses loan purposes (codebook, MASTER LOAN PURPOSE LIST). Only code 1
# (own home purchase, or a vacation property) is clearly a mortgage. Education shares code 9
# with medical, and investment real estate shares code 7 with business, so both stay "other";
# every installment slot carries a rate, so only Platinum's mortgage exclusion sees the kind.
_PURPOSE_STUDENT: set[int] = set()
_PURPOSE_MORTGAGE = {1}


def x_columns() -> list[str]:
    """The raw `X` questions read from the full public dataset."""
    cols = ["X7132"]
    for balance, rate, kind in _SLOTS:
        cols.append(balance)
        if rate:
            cols.append(rate)
        if isinstance(kind, tuple):
            cols.append(kind[1])
    return cols


def _read(path: Path | str, wanted: list[str]) -> pd.DataFrame:
    """Read only `wanted` columns, matching headers case-insensitively (upper-cased)."""
    header = pd.read_csv(path, nrows=0).columns
    by_upper = {c.upper(): c for c in header}
    missing = [c for c in wanted if c not in by_upper]
    if missing:
        raise ValueError(f"{path} is missing columns: {', '.join(missing)}")
    df = pd.read_csv(path, usecols=[by_upper[c] for c in wanted])
    df.columns = [c.upper() for c in df.columns]
    return df


def _rate(code: float) -> float:
    """A codebook rate (percent x 100; -1 means no interest, 0 or blank means none asked)."""
    if code is None or pd.isna(code) or code == 0:
        return math.nan
    if code < 0:
        return 0.0
    return code / 100


def _kind(kind, row) -> str:
    if isinstance(kind, str):
        return kind
    what, col = kind
    if what == "heloc":
        return "mortgage" if row[col] == 1 else "other"
    code = row[col]
    if code in _PURPOSE_STUDENT:
        return "student"
    if code in _PURPOSE_MORTGAGE:
        return "mortgage"
    return "other"


def _loans(row) -> list[Loan]:
    loans = []
    for balance_col, rate_col, kind in _SLOTS:
        balance = row[balance_col]
        if pd.isna(balance) or balance <= 0:
            continue
        rate = _rate(row[rate_col]) if rate_col else math.nan
        loans.append(Loan(float(balance), rate, _kind(kind, row)))
    return loans


def load(summary_path: Path | str, full_path: Path | str | None = None) -> pd.DataFrame:
    """One row per household per implicate, in the columns the rank tests read.

    Reads the summary extract (`SCFP2025`) and the raw `X` questions from the full public
    dataset (`P25I6`), joined on `Y1`; with no `full_path`, the `X` columns come from the
    summary file too. Headers are matched case-insensitively.

    Columns: household (`YY1`), implicate (1-5), weight (`WGT`), age, household_type (couple,
    single_male, single_female), liq, card_balance, card_rate (percent, NaN when unknown),
    loans (a list of `Loan(balance, rate, kind)`), gold_spending and fi_spending (annual),
    investable (counted assets, undiscounted) and retirement (the retirement-account part of
    investable).

    For `item_rows`: debt_card, debt_auto, debt_student, debt_mortgage (the home, home equity
    lines included), debt_other, debt_total, debt_to_income and payment_to_income (ratios, not
    percent), payment_over_40 and saved (bools), asset_cash, asset_retirement,
    asset_investments, home_equity (`HOUSES` - `MRTHEL`), and owner (bool).
    """
    summary = _read(summary_path, _SUMMARY)
    x = _read(full_path or summary_path, ["Y1", *x_columns()])
    raw = summary.merge(x, on="Y1", how="left", validate="one_to_one", indicator=True)
    unmatched = raw.loc[raw["_merge"] != "both", "Y1"]
    if not unmatched.empty:
        raise ValueError(f"no full-dataset row for Y1 {', '.join(map(str, unmatched[:5]))}")

    out = pd.DataFrame(index=raw.index)
    out["household"] = raw["YY1"]
    out["implicate"] = raw["Y1"] % 10
    out["weight"] = raw["WGT"].astype(float)
    out["age"] = raw["AGE"]
    out["household_type"] = np.where(
        raw["MARRIED"] == 1,
        "couple",
        np.where(raw["HHSEX"] == 1, "single_male", "single_female"),
    )
    out["liq"] = raw["LIQ"].astype(float)
    out["card_balance"] = raw["CCBAL"].astype(float)
    out["card_rate"] = raw["X7132"].map(_rate)
    out["loans"] = raw.apply(_loans, axis=1)
    non_card_payments = raw["TPAY"] - CARD_PAYMENT_SHARE * raw["CCBAL"]
    out["gold_spending"] = raw["TOTSPENDNH"] + 12 * raw["RENT"] + 12 * non_card_payments
    out["fi_spending"] = raw["TOTSPENDNH"] + 12 * raw["RENT"] + 12 * raw["MORTPAY"]
    out["investable"] = (
        raw[["LIQ", "CDS", "NMMF", "STOCKS", "BOND", "SAVBND", "OTHMA", "RETQLIQ"]].sum(axis=1)
        + raw["ORESRE"]
        - raw["RESDBT"]
        + raw["NNRESRE"]
    ).astype(float)
    out["retirement"] = raw["RETQLIQ"].astype(float)

    out["debt_card"] = raw["CCBAL"].astype(float)
    out["debt_auto"] = raw["VEH_INST"].astype(float)
    out["debt_student"] = raw["EDN_INST"].astype(float)
    out["debt_mortgage"] = raw["MRTHEL"].astype(float)
    out["debt_other"] = raw[["RESDBT", "OTHLOC", "OTH_INST", "ODEBT"]].sum(axis=1).astype(float)
    out["debt_total"] = raw["DEBT"].astype(float)
    out["debt_to_income"] = raw["DEBT2INC"].astype(float)
    out["payment_to_income"] = raw["PIRTOTAL"].astype(float)
    out["payment_over_40"] = raw["PIR40"] == 1
    out["saved"] = raw["SAVED"] == 1
    out["asset_cash"] = (raw["LIQ"] + raw["CDS"]).astype(float)
    out["asset_retirement"] = raw["RETQLIQ"].astype(float)
    out["asset_investments"] = raw[["STOCKS", "NMMF", "BOND", "SAVBND"]].sum(axis=1).astype(float)
    out["owner"] = raw["HOUSECL"] == 1
    out["home_equity"] = (raw["HOUSES"] - raw["MRTHEL"]).astype(float)
    return out


def _cents(values) -> pd.Series:
    return np.round(values.astype(float), 2)


def _silver_loans_ok(loans: list[Loan], max_apr: float) -> bool:
    # Silver leaves mortgages out, like the app (Dec 25, 2026): Platinum allows a mortgage.
    for loan in loans:
        if loan.kind == "mortgage":
            continue
        if math.isnan(loan.rate):
            if loan.kind != "student":
                return False
        elif loan.rate > max_apr:
            return False
    return True


def _platinum_debt(loans: list[Loan], cover_below_apr: float) -> float:
    """The non-mortgage balance savings must cover, or inf when a loan can't be covered.

    A student loan with no rate (the SCF asks none) is never known to be over the limit, so it
    counts as covered low-rate debt; any other loan with no rate can't be covered.
    """
    total = 0.0
    for loan in loans:
        if loan.kind == "mortgage":
            continue
        if math.isnan(loan.rate):
            if loan.kind != "student":
                return math.inf
        elif loan.rate >= cover_below_apr:
            return math.inf
        total += loan.balance
    return total


def _counted(df: pd.DataFrame, rules: RankThresholds) -> pd.Series:
    """The assets Diamond to Legend count: investable, less the pre-tax discount on retirement."""
    return _cents(df["investable"] - float(rules.pre_tax_discount) * df["retirement"])


def months_saved(df: pd.DataFrame) -> pd.Series:
    """Liquid savings in months of Gold spending (0 where that spending is 0)."""
    monthly = df["gold_spending"] / 12
    return (_cents(df["liq"]) / monthly.where(monthly > 0)).fillna(0.0).round(MEASURE_PLACES)


def years_saved(df: pd.DataFrame, rules: RankThresholds) -> pd.Series:
    """Counted assets in years of FI spending (0 where that spending is 0)."""
    spending = df["fi_spending"]
    return (_counted(df, rules) / spending.where(spending > 0)).fillna(0.0).round(MEASURE_PLACES)


def rank_flags(df: pd.DataFrame, rules: RankThresholds) -> pd.DataFrame:
    """One bool column per rank in `RANKS`, stacked: true only if every lower rank is true too."""
    max_apr = float(rules.max_apr)
    cover = float(rules.cover_below_apr)
    liq = _cents(df["liq"])
    gold_target = _cents((df["gold_spending"] * rules.spending_months / 12).clip(lower=0))

    card_ok = (df["card_balance"] <= 0) | (df["card_rate"] <= max_apr)
    silver_loans_ok = df["loans"].map(lambda loans: _silver_loans_ok(loans, max_apr))
    platinum_debt = df["loans"].map(lambda loans: _platinum_debt(loans, cover))
    cover_pool = _cents((liq - gold_target).clip(lower=0))

    counted = _counted(df, rules)
    raw = {
        "bronze": liq >= float(rules.emergency_fund),
        "silver": card_ok & silver_loans_ok,
        "gold": liq >= gold_target,
        "platinum": (df["card_balance"] <= 0) & (cover_pool >= _cents(platinum_debt)),
    }
    for rank in SCALED_TO_SPENDING:
        target = _cents((df["fi_spending"] * rules.spending_multiples[rank]).clip(lower=0))
        raw[rank] = (counted >= target) & ((target > 0) | (counted > 0))

    flags = pd.DataFrame(raw, index=df.index)[RANKS].astype(bool)
    return flags.cummin(axis=1)


@dataclass(frozen=True, kw_only=True)
class ShareRow:
    source: str = "SCF"
    survey_year: int
    unit: str = "household"
    age_band: str
    household_type: str
    rank: str
    share: float  # rounded to 5 decimals, for numeric(6,5)
    sample_size: int  # distinct households
    households: int  # distinct households that hold the rank in all five implicates


def _complete_households(sub: pd.DataFrame) -> pd.Series:
    """Per household (bool): present in all five implicates."""
    return sub.groupby("household")["implicate"].nunique() == IMPLICATES


def _in_all_implicates(sub: pd.DataFrame, held: pd.DataFrame) -> pd.Series:
    """Per column of `held` (bool, aligned with `sub`): households true in all five implicates."""
    per_household = held.groupby(sub["household"]).sum()
    complete = _complete_households(sub)
    return ((per_household == IMPLICATES) & complete.to_numpy()[:, None]).sum()


def share_rows(
    df: pd.DataFrame,
    rules: RankThresholds,
    survey_year: int,
    *,
    min_sample: int = groups.MIN_SHARE_SAMPLE,
) -> list[ShareRow]:
    """The weighted share of each group meeting each rank (stacked), averaged over implicates.

    Groups with fewer than `min_sample` distinct households produce no rows. Only fixture
    builds (`build --fixtures`) lower it from `groups.MIN_SHARE_SAMPLE`.
    """
    data = df.join(rank_flags(df, rules))
    rows = []
    for band, kind, sub in groups.expand(data, "age", "household_type"):
        sample_size = int(sub["household"].nunique())
        if sample_size < min_sample:
            continue
        holders = _in_all_implicates(sub, sub[RANKS])
        for rank in RANKS:
            share = stats.across_implicates(
                sub, "implicate", lambda d, r=rank: stats.weighted_share(d[r], d["weight"])
            )
            rows.append(
                ShareRow(
                    survey_year=survey_year,
                    age_band=band,
                    household_type=kind,
                    rank=rank,
                    share=round(share, 5),
                    sample_size=sample_size,
                    households=int(holders[rank]),
                )
            )
    return rows


@dataclass(frozen=True, kw_only=True)
class DepthRow:
    """The share of a group holding a rank with at least `value` saved (months or years)."""

    source: str = "SCF"
    survey_year: int
    unit: str = "household"
    age_band: str
    household_type: str
    rank: str
    value: int
    share: float  # rounded to 5 decimals
    households: int  # distinct households that reach it in all five implicates
    sample_size: int  # distinct households


def _depth_steps(rules: RankThresholds) -> dict[str, range]:
    steps = {"gold": range(rules.spending_months, MAX_GOLD_MONTHS + 1)}
    for rank in SCALED_TO_SPENDING:
        steps[rank] = range(rules.spending_multiples[rank], MAX_YEARS + 1)
    return steps


def _at_least(sorted_values: np.ndarray, cum_weights: np.ndarray, steps: range) -> np.ndarray:
    """Weight on values >= each step, from values sorted ascending and their weights' suffix sums."""
    return cum_weights[np.searchsorted(sorted_values, list(steps), side="left")]


class _CurveStep(NamedTuple):
    age_band: str
    household_type: str
    key: str
    value: int
    share: float
    households: int
    sample_size: int


def _curves(
    df: pd.DataFrame, held: pd.DataFrame, steps: dict[str, range], min_sample: int
) -> Iterator[_CurveStep]:
    """Per group and column of `held`, the share and households at or above each of its steps.

    A measure of -1 never counts. `share` is averaged over the implicates; `households` counts
    those at the step in all five.
    """
    data = df[["household", "implicate", "weight", "age", "household_type"]].join(held)
    for band, kind, sub in groups.expand(data, "age", "household_type"):
        sample_size = int(sub["household"].nunique())
        if sample_size < min_sample:
            continue
        if (sub.groupby("implicate")["weight"].sum() <= 0).any():
            raise ValueError("no usable rows")
        complete = _complete_households(sub)
        implicates = list(sub[sub["weight"] > 0].groupby("implicate"))
        for key, key_steps in steps.items():
            shares = np.zeros(len(key_steps))
            for _, imp in implicates:
                order = np.argsort(imp[key].to_numpy(), kind="stable")
                values = imp[key].to_numpy()[order]
                suffix = np.append(np.cumsum(imp["weight"].to_numpy()[order][::-1])[::-1], 0.0)
                shares += _at_least(values, suffix, key_steps) / imp["weight"].sum()
            shares /= len(implicates)
            reach = np.sort(sub.groupby("household")[key].min().where(complete, -1.0))
            counts = len(reach) - np.searchsorted(reach, list(key_steps), side="left")
            for step, share, count in zip(key_steps, shares, counts, strict=True):
                yield _CurveStep(
                    band, kind, key, step, round(float(share), 5), int(count), sample_size
                )


def depth_rows(
    df: pd.DataFrame,
    rules: RankThresholds,
    survey_year: int,
    *,
    min_sample: int = groups.MIN_SHARE_SAMPLE,
) -> list[DepthRow]:
    """For each group and savings rank, the share holding it with at least each step saved.

    Gold steps are months of spending, Diamond to Legend years. A household holds a rank by its
    stacked flag, and `share` is the implicate-averaged weighted share holding it with at least
    the step saved. `households` counts those reaching the step in all five implicates, zero
    included. Groups below `min_sample` produce no rows.
    """
    flags = rank_flags(df, rules)
    years = years_saved(df, rules)
    measures = {"gold": months_saved(df), **{rank: years for rank in SCALED_TO_SPENDING}}
    steps = _depth_steps(rules)
    # A measure of -1 is below every step: not holding the rank.
    held = pd.DataFrame(
        {rank: measures[rank].where(flags[rank], -1.0) for rank in steps}, index=df.index
    )
    return [
        DepthRow(
            survey_year=survey_year,
            age_band=c.age_band,
            household_type=c.household_type,
            rank=c.key,
            value=c.value,
            share=c.share,
            households=c.households,
            sample_size=c.sample_size,
        )
        for c in _curves(df, held, steps, min_sample)
    ]


@dataclass(frozen=True, kw_only=True)
class SavingsRow:
    """Of a group's households at `rank` or lower, the share with at least `value` saved."""

    source: str = "SCF"
    survey_year: int
    unit: str = "household"
    age_band: str
    household_type: str
    rank: str
    unit_saved: str  # "months" (Gold's measure) or "years" (Diamond to Legend's)
    value: int
    share: float  # rounded to 5 decimals
    households: int  # distinct households at the rank or lower and the step in all five implicates
    sample_size: int  # distinct households at the rank or lower in any implicate


LADDER = ["iron", *RANKS]
# The ranks a household measured in each unit can fall to. Nobody falls to Legend.
SAVINGS_RANKS = {"months": LADDER[: LADDER.index("gold") + 1], "years": LADDER[:-1]}


def savings_rows(
    df: pd.DataFrame,
    rules: RankThresholds,
    survey_year: int,
    *,
    min_sample: int = groups.MIN_SHARE_SAMPLE,
) -> list[SavingsRow]:
    """Among each group's households at each rank or lower, the share with each step saved.

    A household is at a rank or lower when it doesn't meet the next one (stacked). Steps start at 1
    and stop at the same caps as `depth_rows`, and are counted the same way. `min_sample` applies
    to the households at the rank or lower, not the whole group.
    """
    flags = rank_flags(df, rules)
    measures = pd.DataFrame(
        {"months": months_saved(df), "years": years_saved(df, rules)}, index=df.index
    )
    caps = {"months": MAX_GOLD_MONTHS, "years": MAX_YEARS}
    out: list[SavingsRow] = []
    for rank, above in zip(LADDER, RANKS, strict=False):
        steps = {
            unit: range(1, caps[unit] + 1) for unit, ranks in SAVINGS_RANKS.items() if rank in ranks
        }
        at_or_lower = ~flags[above]
        for c in _curves(df[at_or_lower], measures[at_or_lower], steps, min_sample):
            out.append(
                SavingsRow(
                    survey_year=survey_year,
                    age_band=c.age_band,
                    household_type=c.household_type,
                    rank=rank,
                    unit_saved=c.key,
                    value=c.value,
                    share=c.share,
                    households=c.households,
                    sample_size=c.sample_size,
                )
            )
    return out


def _percent(ratio: float) -> Decimal:
    """A ratio as percent, rounded to cents (0.35 -> 35.00); never inflation-adjusted."""
    return (Decimal(repr(float(ratio))) * 100).quantize(rows.CENT, rounding=ROUND_HALF_EVEN)


def _households(df: pd.DataFrame) -> int:
    return int(df["household"].nunique())


def _share(sub: pd.DataFrame, mask_col: str) -> float:
    """The weighted share where `mask_col` is true, averaged over implicates, to 5 decimals."""
    share = stats.across_implicates(
        sub, "implicate", lambda d: stats.weighted_share(d[mask_col], d["weight"])
    )
    return round(share, 5)


def _cuts(sub: pd.DataFrame, col: str) -> list[float]:
    """p1..p99 of `col` per implicate, averaged element-wise over the implicates."""
    return stats.across_implicates(
        sub, "implicate", lambda d: stats.weighted_percentiles(d[col], d["weight"])
    )


def _holder_median(holders: pd.DataFrame, col: str) -> float:
    """The weighted median (p50) among holders, averaged over the implicates that have any."""
    medians = [
        stats.weighted_percentiles(d[col], d["weight"])[49] for _, d in holders.groupby("implicate")
    ]
    return float(np.mean(medians))


def item_rows(
    df: pd.DataFrame,
    *,
    cpi_factor: float,
    min_share: int = groups.MIN_SHARE_SAMPLE,
    min_percentile: int = groups.MIN_PERCENTILE_SAMPLE,
    survey_year: int = SURVEY_YEAR,
) -> list[ItemRow]:
    """The debt, ratio, saved, and asset rows per group, averaged over implicates.

    `df` is `load`'s output. Shares (`debt_holder_share`, `payment_over_40_share`,
    `saved_share`, `home_ownership`) need `min_share` distinct households in the group;
    `debt_holder_median` needs `min_share` distinct holders. Cut points p1..p99 (`debt_total`,
    `debt_to_income`, `payment_to_income`, `asset`) need `min_percentile` distinct households,
    and for `home_equity`, owners. Dollar values are adjusted by `cpi_factor`; ratios are
    stored as percent and shares as 0-1 (5 decimals), neither adjusted. Only fixture builds
    lower the minimums.
    """
    usable = df[df["weight"] > 0]
    out: list[ItemRow] = []
    for band, kind, sub in groups.expand(usable, "age", "household_type"):
        group = _Group(survey_year, band, kind, cpi_factor, out)
        if _households(sub) >= min_share:
            group.shares(sub, min_share)
        group.cuts("debt_total", None, sub, "debt_total", min_percentile, group.dollars)
        group.cuts("debt_to_income", None, sub, "debt_to_income", min_percentile, _percent)
        group.cuts("payment_to_income", None, sub, "payment_to_income", min_percentile, _percent)
        for item in ASSET_ITEMS:
            # Home equity is over owners only; the other assets over every household.
            among, col = (
                (sub[sub["owner"]], item) if item == "home_equity" else (sub, f"asset_{item}")
            )
            group.cuts("asset", item, among, col, min_percentile, group.dollars)
    return out


@dataclass
class _Group:
    """Appends one group's `ItemRow`s to `out`."""

    survey_year: int
    band: str
    kind: str
    cpi_factor: float
    out: list[ItemRow]

    def dollars(self, value: float) -> Decimal:
        return rows.adjust(value, self.cpi_factor)

    def add(self, metric, item=None, *, sample, percentile=None, value=None, share=None):
        self.out.append(
            ItemRow(
                source="SCF",
                survey_year=self.survey_year,
                unit="household",
                age_band=self.band,
                household_type=self.kind,
                metric=metric,
                item=item,
                percentile=percentile,
                value=value,
                share=share,
                sample_size=sample,
            )
        )

    def shares(self, sub: pd.DataFrame, min_share: int) -> None:
        """Holder shares and medians per debt type, then the whole-household shares."""
        size = _households(sub)
        data = sub.assign(**{f"holds_{i}": sub[f"debt_{i}"] > 0 for i in DEBT_ITEMS})
        for item in DEBT_ITEMS:
            holds = f"holds_{item}"
            self.add("debt_holder_share", item, share=_share(data, holds), sample=size)
            holders = data[data[holds]]
            count = _households(holders)
            if count and count >= min_share:
                median = self.dollars(_holder_median(holders, f"debt_{item}"))
                self.add("debt_holder_median", item, value=median, sample=count)
        self.add("payment_over_40_share", share=_share(sub, "payment_over_40"), sample=size)
        self.add("saved_share", share=_share(sub, "saved"), sample=size)
        self.add("home_ownership", share=_share(sub, "owner"), sample=size)

    def cuts(self, metric, item, among: pd.DataFrame, col: str, min_sample: int, to_value):
        """p1..p99 of `col` over `among`, when it has `min_sample` distinct households."""
        sample = _households(among)
        if sample == 0 or sample < min_sample:
            return
        for percentile, cut in enumerate(_cuts(among, col), start=1):
            self.add(metric, item, percentile=percentile, value=to_value(cut), sample=sample)
