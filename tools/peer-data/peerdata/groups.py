"""Peer groups: age band by household type."""

from collections.abc import Iterator

import pandas as pd

AGE_BANDS = ["under_35", "35_44", "45_54", "55_64", "65_74", "75_plus"]
HOUSEHOLD_TYPES = ["couple", "single_male", "single_female", "single", "all"]
MIN_SHARE_SAMPLE = 100
MIN_PERCENTILE_SAMPLE = 200
# Households a rank share or a depth step needs before it is shown. The pipeline only records
# counts; the server's PeerFloor applies the floor.
MIN_HOUSEHOLDS = 5

_SINGLES = ("single_male", "single_female")


def age_band(age: int) -> str:
    """The band an age falls in. A missing age (None or NaN) raises ValueError."""
    if age is None or pd.isna(age):
        raise ValueError("age is missing")
    if age < 35:
        return "under_35"
    if age < 45:
        return "35_44"
    if age < 55:
        return "45_54"
    if age < 65:
        return "55_64"
    if age < 75:
        return "65_74"
    return "75_plus"


def expand(
    df: pd.DataFrame, age_col: str, type_col: str
) -> Iterator[tuple[str, str, pd.DataFrame]]:
    """Yield (age_band, household_type, rows) for every group.

    `age_col` holds ages (mapped with `age_band`), not bands. Yields each band with couple,
    single_male and single_female, with `single` (single_male or single_female) and with `all`,
    then ("all", "all"). A row with a missing age is in no band, only in ("all", "all"). The
    sample minimums are not applied here.
    """
    bands = df[age_col].map(lambda age: None if pd.isna(age) else age_band(age))
    for band in AGE_BANDS:
        in_band = df[bands == band]
        for kind in ("couple", "single_male", "single_female"):
            yield band, kind, in_band[in_band[type_col] == kind]
        yield band, "single", in_band[in_band[type_col].isin(_SINGLES)]
        yield band, "all", in_band
    yield "all", "all", df
