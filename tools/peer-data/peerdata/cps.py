"""After-tax income percentiles from the Census Bureau's CPS ASEC.

The variables, the after-tax definitions, and the gaps are in METHODS.md ("CPS ASEC: after-tax
income percentiles").
"""

from pathlib import Path

import pandas as pd

from peerdata import groups, rows
from peerdata.rows import PercentileRow

SURVEY_YEAR = 2026
INTERVIEWED = 1  # H_HHTYPE
HOUSEHOLDER = (1, 2)  # A_EXPRRP: reference person with relatives, without relatives
ADULT = 18

HOUSEHOLD_COLUMNS = ["H_SEQ", "HSUP_WGT", "H_HHTYPE"]
PERSON_COLUMNS = [
    "PH_SEQ", "A_LINENO", "A_EXPRRP", "A_SPOUSE", "PECOHAB", "PEPAR1", "PEPAR2", "A_AGE",
    "A_SEX", "MARSUPWT", "PTOTVAL", "FICA", "FEDTAX_AC", "STATETAX_A", "DEP_STAT",
]  # fmt: skip
_TAXES = ["FEDTAX_AC", "STATETAX_A"]


def _one(folder: Path, pattern: str) -> Path:
    found = sorted(folder.glob(pattern))
    if len(found) != 1:
        raise ValueError(f"expected one {pattern} in {folder}, found {len(found)}")
    return found[0]


def read(folder: Path | str) -> tuple[pd.DataFrame, pd.DataFrame]:
    """(households, persons) from the unzipped public-use CSVs in `folder`.

    Reads the one `hhpub*.csv` and `pppub*.csv` there (`hhpub26.csv`, `pppub26.csv` for the
    2026 ASEC), only the needed columns.
    """
    folder = Path(folder)
    households = rows.read_columns(_one(folder, "hhpub*.csv"), HOUSEHOLD_COLUMNS)
    persons = rows.read_columns(_one(folder, "pppub*.csv"), PERSON_COLUMNS)
    return households, persons


def after_tax_household(persons: pd.DataFrame) -> pd.Series:
    """After-tax income per household (indexed by `PH_SEQ`).

    Members' `PTOTVAL` minus every member's `FICA` minus each tax unit's `FEDTAX_AC` and
    `STATETAX_A`. Those sit on the tax unit head's record only (and a dependent filer's), so
    summing them over members takes each unit's taxes once.
    """
    net = persons["PTOTVAL"] - persons["FICA"] - persons[_TAXES].sum(axis=1)
    return net.groupby(persons["PH_SEQ"]).sum()


def after_tax_person(persons: pd.DataFrame) -> pd.Series:
    """After-tax income per person: `PTOTVAL` minus own `FICA`, minus own federal and state
    tax only when the person heads their own tax unit (not a dependent, `DEP_STAT` = 0)."""
    heads_own_unit = persons["DEP_STAT"] == 0
    taxes = persons[_TAXES].sum(axis=1).where(heads_own_unit, 0)
    return persons["PTOTVAL"] - persons["FICA"] - taxes


def household_records(households: pd.DataFrame, persons: pd.DataFrame) -> pd.DataFrame:
    """One row per interviewed household with a householder.

    Columns: household (`H_SEQ`), age, household_type, value (after-tax income), weight
    (`HSUP_WGT`).
    """
    interviewed = households[households["H_HHTYPE"] == INTERVIEWED].set_index("H_SEQ")
    heads = persons[persons["A_EXPRRP"].isin(HOUSEHOLDER)].drop_duplicates("PH_SEQ")
    heads = heads.set_index("PH_SEQ")
    ids = interviewed.index.intersection(heads.index)
    head = heads.loc[ids]
    partnered = (head["A_SPOUSE"] > 0) | (head["PECOHAB"] > 0)
    out = pd.DataFrame(
        {
            "age": head["A_AGE"],
            "household_type": rows.single_by_sex(head["A_SEX"]).where(~partnered, "couple"),
            "value": after_tax_household(persons).reindex(ids).astype(float),
            "weight": interviewed.loc[ids, "HSUP_WGT"].astype(float),
        }
    )
    return out.rename_axis("household").reset_index()


def person_records(persons: pd.DataFrame) -> pd.DataFrame:
    """One row per unpartnered adult, not the householder, living with at least one parent.

    Columns: household, line, age, household_type (single_male or single_female), value
    (after-tax income), weight (`MARSUPWT`).
    """
    unpartnered = (persons["A_SPOUSE"] <= 0) & (persons["PECOHAB"] <= 0)
    with_parent = (persons["PEPAR1"] > 0) | (persons["PEPAR2"] > 0)
    # The householder isn't living in a parent's home, even when a parent lives with them.
    not_householder = ~persons["A_EXPRRP"].isin(HOUSEHOLDER)
    p = persons[(persons["A_AGE"] >= ADULT) & unpartnered & with_parent & not_householder]
    return pd.DataFrame(
        {
            "household": p["PH_SEQ"],
            "line": p["A_LINENO"],
            "age": p["A_AGE"],
            "household_type": rows.single_by_sex(p["A_SEX"]),
            "value": after_tax_person(p).astype(float),
            "weight": p["MARSUPWT"].astype(float),
        }
    ).reset_index(drop=True)


def percentile_rows(
    path: Path | str,
    cpi_factor: float,
    survey_year: int = SURVEY_YEAR,
    *,
    min_sample: int = groups.MIN_PERCENTILE_SAMPLE,
) -> list[PercentileRow]:
    """Household and person after-tax income cut points, p1..p99 per group.

    `path` is the folder holding `hhpub26.csv` and `pppub26.csv`. `cpi_factor` restates
    calendar-2025 dollars (the income year) in the target month's dollars.
    """
    households, persons = read(path)
    common = {
        "min_sample": min_sample,
        "source": "CPS",
        "survey_year": survey_year,
        "metric": "income_after_tax",
    }
    return rows.percentile_rows(
        household_records(households, persons),
        unit="household",
        cpi_factor=cpi_factor,
        **common,
    ) + rows.percentile_rows(
        person_records(persons), unit="person", cpi_factor=cpi_factor, **common
    )
