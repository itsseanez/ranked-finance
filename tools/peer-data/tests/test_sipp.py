import csv
from decimal import Decimal
from pathlib import Path

import pytest

from peerdata import sipp
from peerdata.groups import MIN_PERCENTILE_SAMPLE
from peerdata.rows import PercentileRow

FIXTURE = Path(__file__).parent / "fixtures/sipp_small.csv"

COLUMNS = [
    "SSUID", "SHHADID", "MONTHCODE", "ERESIDENCEID", "PNUM", "RIN_UNIV", "ERELRPE", "ESEX",
    "TAGE_EHC", "EPNSPOUS_EHC", "EPNCOHAB_EHC", "RPNPAR1_EHC", "RPNPAR2_EHC", "THNETWORTH",
    "TNETWORTH", "WPFINWGT",
]  # fmt: skip


def write_households(path, households):
    """A pipe-delimited file of December records, one householder per (age, sex, net worth)."""
    with open(path, "w", newline="") as f:
        out = csv.DictWriter(f, COLUMNS, delimiter="|", lineterminator="\n")
        out.writeheader()
        for i, (age, sex, net_worth) in enumerate(households):
            out.writerow(
                {
                    "SSUID": f"{i:012d}", "SHHADID": "011", "MONTHCODE": 12,
                    "ERESIDENCEID": "100001", "PNUM": 101, "RIN_UNIV": 1, "ERELRPE": 2,
                    "ESEX": sex, "TAGE_EHC": age, "THNETWORTH": net_worth,
                    "TNETWORTH": net_worth, "WPFINWGT": 1000,
                }
            )  # fmt: skip
    return path


@pytest.fixture
def december():
    return sipp.read(FIXTURE)


def by_ssuid(records):
    return records.set_index("ssuid")


def test_sipp_one_row_per_household_december(december):
    records = by_ssuid(sipp.household_records(december))
    assert records.index.is_unique  # 12 monthly records became one
    one = records.loc["000000000001"]
    assert one["age"] == 45
    assert one["weight"] == pytest.approx(1012.5)
    assert one["value"] == 50000
    # The sixth household is out of universe in December. No row per extra member.
    assert sorted(records.index) == [f"{i:012d}" for i in (1, 2, 3, 4, 5, 7)]


def test_sipp_couple_detection(december):
    kinds = by_ssuid(sipp.household_records(december))["household_type"].to_dict()
    assert kinds == {
        "000000000001": "single_female",
        "000000000002": "couple",  # spouse in the household
        "000000000003": "couple",  # unmarried partner
        "000000000004": "single_male",  # wife moved out in October
        "000000000005": "single_female",
        "000000000007": "single_male",
    }


def test_sipp_household_uses_householder_weight_and_keeps_negative_net_worth(december):
    records = by_ssuid(sipp.household_records(december))
    assert records.loc["000000000002", "weight"] == pytest.approx(2000.25)
    assert records.loc["000000000003", "value"] == -15000


def test_sipp_person_rows_for_adult_children(december):
    people = sipp.person_records(december)
    # Only the unpartnered son of 25: not his partnered sister, her partner, the child of 10, or
    # household 7's single householder whose mother lives with him.
    assert len(people) == 1
    son = people.iloc[0]
    assert (son["ssuid"], son["pnum"]) == ("000000000005", 102)
    assert son["age"] == 25
    assert son["household_type"] == "single_male"
    assert son["value"] == 7000
    assert son["weight"] == pytest.approx(5100)


def test_values_inflation_adjusted(tmp_path):
    path = write_households(tmp_path / "pu.csv", [(40, 2, 12345.67)] * MIN_PERCENTILE_SAMPLE)
    rows = sipp.percentile_rows(path, 1.1)
    row = next(r for r in rows if (r.age_band, r.household_type) == ("35_44", "single_female"))
    assert row == PercentileRow(
        source="SIPP",
        survey_year=2025,
        unit="household",
        age_band="35_44",
        household_type="single_female",
        metric="net_worth",
        percentile=row.percentile,
        value=Decimal("13580.24"),
        sample_size=MIN_PERCENTILE_SAMPLE,
    )
    assert {r.value for r in rows} == {Decimal("13580.24")}


def test_negative_cut_points_kept(tmp_path):
    households = [(40, 2, -1000.0)] * 100 + [(40, 2, 5000.0)] * 100
    rows = sipp.percentile_rows(write_households(tmp_path / "pu.csv", households), 1.0)
    p1 = next(r for r in rows if r.age_band == "35_44" and r.household_type == "all")
    assert p1.percentile == 1
    assert p1.value == Decimal("-1000.00")


def test_percentile_groups_below_minimum_omitted(tmp_path):
    households = [(40, 2, 1000.0)] * MIN_PERCENTILE_SAMPLE + [(40, 1, 1000.0)] * (
        MIN_PERCENTILE_SAMPLE - 1
    )
    rows = sipp.percentile_rows(write_households(tmp_path / "pu.csv", households), 1.0)
    groups = {(r.age_band, r.household_type): r.sample_size for r in rows}
    assert groups == {
        ("35_44", "single_female"): 200,
        ("35_44", "single"): 399,
        ("35_44", "all"): 399,
        ("all", "all"): 399,
    }
    assert len(rows) == 4 * 99
    assert sorted({r.percentile for r in rows}) == list(range(1, 100))
