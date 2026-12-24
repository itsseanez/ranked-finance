"""Row types shared by the survey steps, and the percentile rows of the SIPP and CPS steps.

How cut points, inflation, groups, and sample sizes work is in METHODS.md ("Percentile rows").
`ItemRow` carries the per-item rows (CE spending means, SCF debt and asset rows).
"""

from dataclasses import dataclass
from decimal import ROUND_HALF_EVEN, Decimal

import pandas as pd

from peerdata import groups, stats

CENT = Decimal("0.01")


@dataclass(frozen=True, kw_only=True)
class PercentileRow:
    source: str  # SIPP | CPS
    survey_year: int
    unit: str  # household | person
    age_band: str
    household_type: str
    metric: str  # net_worth | income_after_tax
    percentile: int  # 1-99
    value: Decimal  # inflation-adjusted, 2 places, for numeric(14,2)
    sample_size: int  # unweighted households or persons


@dataclass(frozen=True, kw_only=True)
class ItemRow:
    """A row for one item (debt type, asset row, or spending comparison group), or none.

    The new SCF rows and the CE rows use it. A row carries either cut points (`percentile` and
    `value`), a mean (`value` only), or a share (`share` only); the fields it doesn't use are
    None.
    """

    source: str  # SCF | CE
    survey_year: int
    unit: str  # household
    age_band: str
    household_type: str
    metric: str  # spending_mean, debt_holder_share, debt_holder_median, debt_total, ...
    item: str | None  # e.g. groceries, credit_card, cash; None for whole-household metrics
    percentile: int | None  # 1-99 for cut points
    value: Decimal | None  # inflation-adjusted dollars, 2 places, for numeric(14,2)
    share: float | None  # 0-1, weighted
    sample_size: int  # unweighted households (CE: distinct consumer units)


def adjust(value: float, cpi_factor: float) -> Decimal:
    """`value` x `cpi_factor`, rounded to cents (half to even)."""
    return (Decimal(repr(float(value))) * Decimal(repr(float(cpi_factor)))).quantize(
        CENT, rounding=ROUND_HALF_EVEN
    )


def percentile_rows(
    records: pd.DataFrame,
    *,
    source: str,
    survey_year: int,
    unit: str,
    metric: str,
    cpi_factor: float,
    min_sample: int = groups.MIN_PERCENTILE_SAMPLE,
) -> list[PercentileRow]:
    """p1..p99 of `value` per group, weighted by `weight`.

    `records` has one row per household or person, with `age`, `household_type` (couple,
    single_male, single_female), `value`, and `weight`. Rows with a missing value or a missing
    or non-positive weight are dropped first. Groups with fewer than `min_sample` rows produce
    none; only fixture builds (`build --fixtures`) lower it from `groups.MIN_PERCENTILE_SAMPLE`.
    """
    usable = records[records["value"].notna() & (records["weight"] > 0)]
    rows = []
    for band, kind, sub in groups.expand(usable, "age", "household_type"):
        if len(sub) < min_sample:
            continue
        cuts = stats.weighted_percentiles(sub["value"], sub["weight"])
        for percentile, cut in enumerate(cuts, start=1):
            rows.append(
                PercentileRow(
                    source=source,
                    survey_year=survey_year,
                    unit=unit,
                    age_band=band,
                    household_type=kind,
                    metric=metric,
                    percentile=percentile,
                    value=adjust(cut, cpi_factor),
                    sample_size=len(sub),
                )
            )
    return rows


def single_by_sex(sex: pd.Series) -> pd.Series:
    """single_male for 1, single_female for 2 (the SIPP and CPS sex codes)."""
    return sex.map({1: "single_male", 2: "single_female"})


def read_columns(
    path, wanted: list[str], *, sep: str = ",", text: tuple[str, ...] = ()
) -> pd.DataFrame:
    """Read only `wanted` columns (headers matched case-insensitively, then upper-cased).

    Columns in `text` are read as strings (ids with leading zeros); the rest as numbers.
    """
    header = pd.read_csv(path, sep=sep, nrows=0).columns
    by_upper = {c.upper(): c for c in header}
    missing = [c for c in wanted if c not in by_upper]
    if missing:
        raise ValueError(f"{path} is missing columns: {', '.join(missing)}")
    dtype = {by_upper[c]: str for c in text}
    df = pd.read_csv(path, sep=sep, usecols=[by_upper[c] for c in wanted], dtype=dtype)
    df.columns = [c.upper() for c in df.columns]
    return df
