"""Net worth percentiles from the Census Bureau's Survey of Income and Program Participation.

The variables and every approximation are in METHODS.md ("SIPP: net worth percentiles").
"""

from pathlib import Path

import pandas as pd

from peerdata import groups, rows
from peerdata.rows import PercentileRow

SURVEY_YEAR = 2025
DECEMBER = 12
HOUSEHOLDER = (1, 2)  # ERELRPE: householder with relatives, with no relatives
ADULT = 18

_IDS = ("SSUID", "SHHADID", "ERESIDENCEID")
COLUMNS = [
    *_IDS, "PNUM", "MONTHCODE", "RIN_UNIV", "ERELRPE", "TAGE_EHC", "ESEX", "EPNSPOUS_EHC",
    "EPNCOHAB_EHC", "RPNPAR1_EHC", "RPNPAR2_EHC", "THNETWORTH", "TNETWORTH", "WPFINWGT",
]  # fmt: skip


def read(path: Path | str) -> pd.DataFrame:
    """The December, in-universe person records of the pipe-delimited public-use file.

    Reads only `COLUMNS`; the full file is about 3 GB and over 5,000 columns.
    """
    df = rows.read_columns(path, COLUMNS, sep="|", text=_IDS)
    return df[(df["MONTHCODE"] == DECEMBER) & (df["RIN_UNIV"] == 1)].reset_index(drop=True)


def _residence(df: pd.DataFrame) -> pd.Series:
    """The December household: sample unit + monthly residence id."""
    return df["SSUID"] + "|" + df["ERESIDENCEID"]


def _present(df: pd.DataFrame, pointer: str) -> pd.Series:
    """Whether the person number in `pointer` has a December record in the same household."""
    residence = _residence(df)
    members = pd.MultiIndex.from_arrays([residence, df["PNUM"].astype(float)])
    pointed = pd.MultiIndex.from_arrays([residence, df[pointer].astype(float)])
    return pd.Series(pointed.isin(members), index=df.index)


def _partnered(df: pd.DataFrame) -> pd.Series:
    return _present(df, "EPNSPOUS_EHC") | _present(df, "EPNCOHAB_EHC")


def household_records(december: pd.DataFrame) -> pd.DataFrame:
    """One row per household: the householder's December record.

    Columns: ssuid, household, age, household_type, value (`THNETWORTH`), weight (the
    householder's `WPFINWGT`).
    """
    partnered = _partnered(december)
    heads = december["ERELRPE"].isin(HOUSEHOLDER)
    h = december[heads]
    return pd.DataFrame(
        {
            "ssuid": h["SSUID"],
            # The Users' Guide splits a residence with two householders by SHHADID.
            "household": _residence(h) + "|" + h["SHHADID"],
            "age": h["TAGE_EHC"],
            "household_type": rows.single_by_sex(h["ESEX"]).where(~partnered[heads], "couple"),
            "value": h["THNETWORTH"].astype(float),
            "weight": h["WPFINWGT"].astype(float),
        }
    ).reset_index(drop=True)


def person_records(december: pd.DataFrame) -> pd.DataFrame:
    """One row per unpartnered adult, not the householder, living with at least one parent.

    Columns: ssuid, pnum, age, household_type (single_male or single_female), value
    (`TNETWORTH`), weight (`WPFINWGT`).
    """
    with_parent = _present(december, "RPNPAR1_EHC") | _present(december, "RPNPAR2_EHC")
    # The householder isn't living in a parent's home, even when a parent lives with them.
    not_householder = ~december["ERELRPE"].isin(HOUSEHOLDER)
    keep = (december["TAGE_EHC"] >= ADULT) & ~_partnered(december) & with_parent & not_householder
    p = december[keep]
    return pd.DataFrame(
        {
            "ssuid": p["SSUID"],
            "pnum": p["PNUM"],
            "age": p["TAGE_EHC"],
            "household_type": rows.single_by_sex(p["ESEX"]),
            "value": p["TNETWORTH"].astype(float),
            "weight": p["WPFINWGT"].astype(float),
        }
    ).reset_index(drop=True)


def percentile_rows(
    path: Path | str,
    cpi_factor: float,
    survey_year: int = SURVEY_YEAR,
    *,
    min_sample: int = groups.MIN_PERCENTILE_SAMPLE,
) -> list[PercentileRow]:
    """Household and person net worth cut points, p1..p99 per group.

    `path` is `pu2025.csv`. `cpi_factor` restates December 2024 dollars (the wealth date) in
    the target month's dollars.
    """
    december = read(path)
    common = {
        "min_sample": min_sample,
        "source": "SIPP",
        "survey_year": survey_year,
        "metric": "net_worth",
    }
    return rows.percentile_rows(
        household_records(december), unit="household", cpi_factor=cpi_factor, **common
    ) + rows.percentile_rows(
        person_records(december), unit="person", cpi_factor=cpi_factor, **common
    )
