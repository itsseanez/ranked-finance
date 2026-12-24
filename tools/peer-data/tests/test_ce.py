from decimal import Decimal
from pathlib import Path

import pandas as pd
import pytest

from peerdata import ce
from peerdata.groups import MIN_PERCENTILE_SAMPLE
from peerdata.rows import ItemRow

FIXTURE = Path(__file__).parent / "fixtures/ce_small"
TINY_UCCS = {
    "groceries": frozenset({"790210", "190904"}),
    "rent": frozenset({"210110"}),
    "gas": frozenset({"470111"}),
    "giving": frozenset({"002120"}),  # a leading zero, as BLS writes it
}


@pytest.fixture
def tiny_map(monkeypatch):
    monkeypatch.setattr(ce, "GROUP_UCCS", TINY_UCCS)


def loaded():
    return ce.load(
        [FIXTURE / "fmli251.csv", FIXTURE / "fmli252.csv"],
        [FIXTURE / "mtbi251.csv", FIXTURE / "mtbi252.csv"],
        memi_paths=[FIXTURE / "memi251.csv", FIXTURE / "memi252.csv"],
    ).set_index("newid")


def quarters(*cus):
    """A frame shaped like `ce.load`'s output, one row per (newid, ...) dict; spending
    columns not given are 0."""
    records = []
    for cu in cus:
        record = {
            "weight": 1.0,
            "months_in_scope": 3,
            "age": 40,
            "household_type": "couple",
            "renter": False,
            **{item: 0.0 for item in ce.GROUP_UCCS},
        }
        record.update(cu)
        records.append(record)
    return pd.DataFrame(records)


def row(rows, item, band="all", kind="all"):
    found = [r for r in rows if (r.item, r.age_band, r.household_type) == (item, band, kind)]
    assert len(found) <= 1
    return found[0] if found else None


# ---- load ------------------------------------------------------------------------------


@pytest.mark.parametrize(
    ("month", "year", "expected"),
    [(1, 2025, 0), (2, 2025, 1), (3, 2025, 2), (4, 2025, 3), (12, 2025, 3),
     (1, 2026, 3), (2, 2026, 2), (3, 2026, 1), (4, 2026, 0), (12, 2024, 0)],
)  # fmt: skip
def test_months_in_scope(month, year, expected):
    got = ce.months_in_scope(pd.Series([month]), pd.Series([year]), 2025)
    assert got.tolist() == [expected]


def test_load_one_row_per_cu_quarter(tiny_map):
    df = loaded()
    # 10021 was interviewed in January 2025: all three reference months are in 2024.
    assert sorted(df.index) == [10011, 10012, 10031, 10041, 10051]
    assert df.loc[10011, "weight"] == 1000.5
    assert df["months_in_scope"].to_dict() == {10011: 1, 10012: 3, 10031: 2, 10041: 3, 10051: 3}
    assert df.loc[10041, "age"] == 70
    assert df["renter"].to_dict() == {
        10011: False,
        10012: False,
        10031: True,
        10041: True,
        10051: False,
    }


def test_load_sums_in_year_spending_per_group(tiny_map):
    df = loaded()
    spend = df[list(TINY_UCCS)].to_dict("index")
    assert spend == {
        # December 2024 groceries (999) are out of the year.
        10011: {"groceries": 300.0, "rent": 0.0, "gas": 0.0, "giving": 0.0},
        10012: {"groceries": 900.0, "rent": 0.0, "gas": 150.0, "giving": 0.0},
        # UCC 999999 is in no group.
        10031: {"groceries": 50.0, "rent": 3000.0, "gas": 0.0, "giving": 0.0},
        10041: {"groceries": 0.0, "rent": 2400.0, "gas": 0.0, "giving": 0.0},
        10051: {"groceries": 0.0, "rent": 0.0, "gas": 0.0, "giving": 40.0},
    }


def test_couple_includes_unmarried_partner(tiny_map):
    kinds = loaded()["household_type"].to_dict()
    assert kinds == {
        10011: "couple",  # married couple family type, spouse in the member file
        10012: "couple",  # married couple family type alone
        10031: "couple",  # "other families", with an unmarried partner (CU_CODE 0)
        10041: "single_female",  # lives with her child: single
        10051: "single_male",
    }


def test_group_uccs_keys():
    expected = {
        "groceries", "eating_out", "alcohol", "rent", "utilities", "gas", "car_upkeep",
        "getting_around", "car_home_insurance", "health_care", "clothing",
        "home_electronics", "entertainment", "personal_care", "childcare_education", "pets",
        "giving", "lodging",
    }  # fmt: skip
    assert set(ce.GROUP_UCCS) <= expected
    # The Interview has no pet food and no personal care products: not compared.
    assert "pets" not in ce.GROUP_UCCS
    assert "personal_care" not in ce.GROUP_UCCS
    # Home goods run 24% under BLS's published mean (no Diary housewares): not compared.
    assert "home_electronics" not in ce.GROUP_UCCS
    # Health care is medical services only: no prescription drugs (54) or supplies (55).
    assert not any(ucc[:2] in ("54", "55") for ucc in ce.GROUP_UCCS["health_care"])
    assert all(ce.GROUP_UCCS.values())
    # No UCC counts in two groups.
    every = [ucc for uccs in ce.GROUP_UCCS.values() for ucc in uccs]
    assert len(every) == len(set(every))
    assert all(len(ucc) == 6 and ucc.isdigit() for ucc in every)


# ---- spending_rows ---------------------------------------------------------------------


def test_mean_uses_months_in_scope():
    df = quarters(
        {"newid": 11, "groceries": 300.0},
        {"newid": 21, "groceries": 300.0},
    )
    rows = ce.spending_rows(df, cpi_factor=1.0, min_sample=1)
    assert row(rows, "groceries").value == Decimal("100.00")

    df = quarters(
        {"newid": 11, "groceries": 300.0},
        {"newid": 21, "groceries": 100.0, "months_in_scope": 1},
    )
    rows = ce.spending_rows(df, cpi_factor=1.0, min_sample=1)
    assert row(rows, "groceries").value == Decimal("100.00")


def test_weights_apply():
    df = quarters(
        {"newid": 11, "weight": 3.0, "groceries": 400.0},
        {"newid": 21, "weight": 1.0, "groceries": 0.0},
    )
    rows = ce.spending_rows(df, cpi_factor=1.0, min_sample=1)
    assert row(rows, "groceries").value == Decimal("100.00")


def test_rent_is_renters_only():
    df = quarters(
        {"newid": 11, "renter": True, "rent": 600.0, "groceries": 300.0},
        {"newid": 12, "renter": True, "rent": 600.0},  # the same CU's next quarter
        {"newid": 21, "renter": True, "rent": 300.0},
        {"newid": 31, "renter": False, "rent": 0.0, "groceries": 300.0},
    )
    rows = ce.spending_rows(df, cpi_factor=1.0, min_sample=1)
    rent = row(rows, "rent")
    assert rent.value == Decimal("166.67")  # 1500 over 9 renter months
    assert rent.sample_size == 2  # CUs 1 and 2, not the owner
    assert row(rows, "groceries").sample_size == 3


def test_small_group_dropped():
    young = [{"newid": i * 10 + 1, "age": 30, "groceries": 300.0} for i in (1, 2)]
    older = [{"newid": i * 10 + 1, "age": 50, "household_type": "single_female"} for i in (3, 4, 5)]
    rows = ce.spending_rows(quarters(*young, *older), cpi_factor=1.0, min_sample=3)
    assert row(rows, "groceries", "under_35", "couple") is None
    assert row(rows, "groceries", "under_35", "all") is None
    assert row(rows, "groceries", "45_54", "single_female").value == Decimal("0.00")
    assert row(rows, "groceries", "45_54", "single").sample_size == 3
    everyone = row(rows, "groceries")
    assert everyone.value == Decimal("40.00")  # 600 over 15 months
    assert everyone.sample_size == 5
    # Rent needs 3 renters too; there are none.
    assert row(rows, "rent") is None


def test_small_group_default_minimum():
    df = quarters(*[{"newid": i * 10 + 1} for i in range(MIN_PERCENTILE_SAMPLE - 1)])
    assert ce.spending_rows(df, cpi_factor=1.0) == []


def test_cpi_applied():
    df = quarters({"newid": 11, "groceries": 300.0})
    rows = ce.spending_rows(df, cpi_factor=1.1, min_sample=1)
    assert row(rows, "groceries").value == Decimal("110.00")


def test_row_shape():
    df = quarters({"newid": 11, "age": 37, "groceries": 300.0})
    rows = ce.spending_rows(df, cpi_factor=1.0, min_sample=1)
    assert row(rows, "groceries", "35_44", "couple") == ItemRow(
        source="CE",
        survey_year=ce.SURVEY_YEAR,
        unit="household",
        age_band="35_44",
        household_type="couple",
        metric="spending_mean",
        item="groceries",
        percentile=None,
        value=Decimal("100.00"),
        share=None,
        sample_size=1,
    )
    # One row per item in every group with enough CUs (couple, the band, all).
    assert len(rows) == 3 * len(ce.GROUP_UCCS) - 3  # no renters: no rent rows


def test_car_upkeep_leaves_out_leases_registration_and_taxes():
    left_out = {
        "450350", "450351", "450352", "450353", "450354",  # car/truck leases
        "510115", "520110", "520310", "950024",  # registration, licenses, vehicle tax
    }  # fmt: skip
    assert not ce.GROUP_UCCS["car_upkeep"] & left_out
    every = {ucc for uccs in ce.GROUP_UCCS.values() for ucc in uccs}
    assert not every & left_out
    assert {"490100", "520531", "520541"} <= ce.GROUP_UCCS["car_upkeep"]  # repairs, parking, tolls


def test_spending_rows_from_files(tiny_map):
    rows = ce.spending_rows(loaded().reset_index(), cpi_factor=1.0, min_sample=1)
    groceries = row(rows, "groceries")
    # (1000.5*300 + 1010*900 + 1500*50) / (1000.5*1 + 1010*3 + 1500*2 + 1200*3 + 1300*3)
    assert groceries.value == Decimal("88.38")
    assert groceries.sample_size == 4  # CU 1001 twice, 1003, 1004, 1005
    rent = row(rows, "rent")
    # Renters 10031 and 10041: (1500*3000 + 1200*2400) / (1500*2 + 1200*3)
    assert rent.value == Decimal("1118.18")
    assert rent.sample_size == 2
