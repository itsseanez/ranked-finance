"""Inflation adjustment with the BLS CPI-U series (NSA, series CUUR0000SA0)."""

from datetime import date

import pandas as pd


def _level(series: pd.DataFrame, month: date) -> float:
    rows = series.loc[series["month"] == month, "value"]
    if rows.empty:
        raise ValueError(f"no CPI value for {month}")
    return float(rows.iloc[0])


def factor(series: pd.DataFrame, from_months: list[date], to_month: date) -> float:
    """Multiplier that restates dollars from `from_months` in `to_month` dollars.

    `series` has a `month` column (a `datetime.date`, the first of the month) and a `value`
    column (float). The "from" level is the average over `from_months`.
    """
    if not from_months:
        raise ValueError("from_months is empty")
    base = sum(_level(series, m) for m in from_months) / len(from_months)
    return _level(series, to_month) / base


def published(series: pd.DataFrame, months: list[date]) -> list[date]:
    """The `months` the series has a value for. BLS skips months it didn't collect (October
    2025, during the federal shutdown), so an average over a year uses the months it has."""
    have = set(series["month"])
    return [m for m in months if m in have]


def latest_month(series: pd.DataFrame) -> date:
    """The most recent month in the series."""
    return series["month"].max()


def read(path) -> pd.DataFrame:
    """The series from a `month,value` CSV (`month` as YYYY-MM-DD, the first of the month).

    `python -m peerdata download` writes this file from the BLS API; months BLS didn't publish
    are left out.
    """
    df = pd.read_csv(path)
    df["month"] = pd.to_datetime(df["month"]).dt.date
    df["value"] = df["value"].astype(float)
    return df[["month", "value"]]
