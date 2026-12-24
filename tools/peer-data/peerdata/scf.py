"""Per-rank shares from the Survey of Consumer Finances (SCF).

The variables and every approximation are in METHODS.md ("SCF: per-rank shares").
"""

import math
from dataclasses import dataclass
from pathlib import Path
from typing import NamedTuple

import numpy as np
import pandas as pd

from peerdata import groups, stats
from peerdata.rules import SCALED_TO_SPENDING, RankThresholds

SURVEY_YEAR = 2025
RANKS = ["bronze", "silver", "gold", "platinum", *SCALED_TO_SPENDING]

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
    "RESDBT", "NNRESRE",
]  # fmt: skip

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
    return out


def _cents(values) -> pd.Series:
    return np.round(values.astype(float), 2)


def _silver_loans_ok(loans: list[Loan], max_apr: float) -> bool:
    for loan in loans:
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

    counted = _cents(df["investable"] - float(rules.pre_tax_discount) * df["retirement"])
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
                )
            )
    return rows
