from datetime import date

import pandas as pd
import pytest

from peerdata.cpi import factor, latest_month


def _series():
    rows = [(date(2024, m, 1), 300.0) for m in range(1, 13)]
    rows += [(date(2026, 10, 1), 328.0), (date(2026, 11, 1), 330.0)]
    return pd.DataFrame(rows, columns=["month", "value"])


def test_cpi_factor():
    f = factor(_series(), [date(2024, m, 1) for m in range(1, 13)], date(2026, 11, 1))
    assert abs(f - 1.1) < 1e-9


def test_latest_month():
    assert latest_month(_series()) == date(2026, 11, 1)


def test_cpi_factor_needs_from_months():
    with pytest.raises(ValueError, match="from_months"):
        factor(_series(), [], date(2026, 11, 1))


def test_published_leaves_out_months_bls_skipped():
    from peerdata.cpi import published

    months = [date(2024, m, 1) for m in range(1, 13)] + [date(2025, 1, 1)]
    assert published(_series(), months) == months[:-1]


def test_read_fixture_series():
    from pathlib import Path

    from peerdata.cpi import read

    series = read(Path(__file__).parent / "fixtures/cpi_small.csv")
    assert latest_month(series) == date(2026, 11, 1)
    assert date(2025, 10, 1) not in set(series["month"])  # BLS published no October 2025
