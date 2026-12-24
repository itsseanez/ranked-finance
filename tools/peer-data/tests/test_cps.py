import csv
from decimal import Decimal
from pathlib import Path

import pandas as pd
import pytest

from peerdata import cps
from peerdata.groups import MIN_PERCENTILE_SAMPLE
from peerdata.rows import PercentileRow

FIXTURE = Path(__file__).parent / "fixtures/cps_small"

HH = ["H_SEQ", "HSUP_WGT", "H_HHTYPE"]
PP = [
    "PH_SEQ", "A_LINENO", "A_EXPRRP", "A_SPOUSE", "PECOHAB", "PEPAR1", "PEPAR2", "A_AGE",
    "A_SEX", "MARSUPWT", "PTOTVAL", "FICA", "FEDTAX_AC", "STATETAX_A", "DEP_STAT",
]  # fmt: skip


def write_households(folder, households):
    """hhpub/pppub files of one-person households, one per (age, sex, income)."""
    folder.mkdir()
    with (
        open(folder / "hhpub26.csv", "w", newline="") as h,
        open(folder / "pppub26.csv", "w", newline="") as p,
    ):
        hh, pp = csv.writer(h), csv.writer(p)
        hh.writerow(HH)
        pp.writerow(PP)
        for i, (age, sex, income) in enumerate(households, start=1):
            hh.writerow([i, 100000, 1])
            pp.writerow([i, 1, 2, 0, -1, -1, -1, age, sex, 100000, income, 0, 0, 0, 0])
    return folder


def people(**columns):
    return pd.DataFrame(columns)


def test_cps_after_tax_household():
    df = people(
        PH_SEQ=[7, 7],
        PTOTVAL=[60000, 40000],
        FICA=[4590, 3060],
        FEDTAX_AC=[9000, 0],  # the tax unit's taxes sit on its head's record
        STATETAX_A=[3000, 0],
        DEP_STAT=[0, 0],
    )
    assert cps.after_tax_household(df).to_dict() == {7: 80350}


def test_cps_after_tax_person_dependent():
    df = people(
        PH_SEQ=[1, 1, 1],
        PTOTVAL=[70000, 8000, 30000],
        FICA=[5355, 612, 2295],
        FEDTAX_AC=[6000, 0, 1500],
        STATETAX_A=[2000, 0, 500],
        DEP_STAT=[0, 1, 0],  # line 2 is line 1's dependent; line 3 heads her own tax unit
    )
    assert cps.after_tax_person(df).tolist() == [56645, 7388, 25705]


def test_cps_household_records_from_files():
    hh, pp = cps.read(FIXTURE)
    records = cps.household_records(hh, pp).set_index("household")
    # Household 3 is a non-interview with no people.
    assert records.to_dict("index") == {
        1: {"age": 40, "household_type": "couple", "value": 80350.0, "weight": 150000.0},
        2: {"age": 50, "household_type": "single_female", "value": 89738.0, "weight": 160000.0},
        4: {"age": 70, "household_type": "couple", "value": 45410.0, "weight": 170000.0},
        5: {"age": 55, "household_type": "single_female", "value": 52940.0, "weight": 180000.0},
    }


def test_cps_person_rows_for_adult_children():
    _, pp = cps.read(FIXTURE)
    records = cps.person_records(pp)
    # Household 5's single householder lives with her mother, in her own home: not a row.
    assert records[["household", "line", "age", "household_type", "value", "weight"]].to_dict(
        "records"
    ) == [
        {"household": 2, "line": 2, "age": 20, "household_type": "single_male",
         "value": 7388.0, "weight": 161000.0},
        {"household": 2, "line": 3, "age": 30, "household_type": "single_female",
         "value": 25705.0, "weight": 162000.0},
    ]  # fmt: skip


def test_values_inflation_adjusted(tmp_path):
    folder = write_households(tmp_path / "cps", [(30, 1, 12345.67)] * MIN_PERCENTILE_SAMPLE)
    rows = cps.percentile_rows(folder, 1.1)
    row = next(r for r in rows if (r.age_band, r.household_type) == ("under_35", "single_male"))
    assert row == PercentileRow(
        source="CPS",
        survey_year=2026,
        unit="household",
        age_band="under_35",
        household_type="single_male",
        metric="income_after_tax",
        percentile=row.percentile,
        value=Decimal("13580.24"),
        sample_size=MIN_PERCENTILE_SAMPLE,
    )
    assert {r.value for r in rows} == {Decimal("13580.24")}


def test_percentile_groups_below_minimum_omitted(tmp_path):
    households = [(30, 1, 1000)] * MIN_PERCENTILE_SAMPLE + [(30, 2, 1000)] * (
        MIN_PERCENTILE_SAMPLE - 1
    )
    rows = cps.percentile_rows(write_households(tmp_path / "cps", households), 1.0)
    groups = {(r.unit, r.age_band, r.household_type): r.sample_size for r in rows}
    assert groups == {
        ("household", "under_35", "single_male"): 200,
        ("household", "under_35", "single"): 399,
        ("household", "under_35", "all"): 399,
        ("household", "all", "all"): 399,
    }


def test_person_rows_have_person_unit(tmp_path):
    folder = tmp_path / "cps"
    folder.mkdir()
    n = MIN_PERCENTILE_SAMPLE
    hh = pd.DataFrame({"H_SEQ": range(1, n + 1), "HSUP_WGT": 1000, "H_HHTYPE": 1})
    parent = {"A_LINENO": 1, "A_EXPRRP": 1, "A_AGE": 55, "A_SEX": 2, "PEPAR1": -1}
    child = {"A_LINENO": 2, "A_EXPRRP": 5, "A_AGE": 24, "A_SEX": 1, "PEPAR1": 1}
    incomes = {1: 50000, 2: 20000}
    pp = pd.DataFrame([{"PH_SEQ": i, **who} for i in range(1, n + 1) for who in (parent, child)])
    pp = pp.assign(
        PTOTVAL=pp["A_LINENO"].map(incomes),
        A_SPOUSE=0,
        PECOHAB=-1,
        PEPAR2=-1,
        MARSUPWT=1000,
        FICA=0,
        FEDTAX_AC=0,
        STATETAX_A=0,
        DEP_STAT=0,
    )
    hh.to_csv(folder / "hhpub26.csv", index=False)
    pp.to_csv(folder / "pppub26.csv", index=False)
    rows = cps.percentile_rows(folder, 1.0)
    person = {(r.age_band, r.household_type) for r in rows if r.unit == "person"}
    assert person == {
        ("under_35", "single_male"),
        ("under_35", "single"),
        ("under_35", "all"),
        ("all", "all"),
    }
    p50 = next(r for r in rows if r.unit == "person" and r.age_band == "all" and r.percentile == 50)
    assert p50.value == Decimal("20000.00")
    assert p50.sample_size == n


def test_read_rejects_folder_without_files(tmp_path):
    with pytest.raises(ValueError, match="hhpub"):
        cps.read(tmp_path)
