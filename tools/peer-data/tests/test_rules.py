import json
from decimal import Decimal
from pathlib import Path

import pytest

from peerdata import rules

RANKS_JSON = Path(__file__).parents[3] / "backend/src/main/resources/ranks/ranks.json"


def test_load_reads_ranks_json():
    t = rules.load(RANKS_JSON)
    assert t.emergency_fund == Decimal("1000.00")
    assert t.max_apr == Decimal("8.000")
    assert t.spending_months == 3
    assert t.cover_below_apr == Decimal("5.000")
    assert t.spending_multiples == {"diamond": 1, "master": 3, "grandmaster": 10, "legend": 25}
    assert t.pre_tax_discount == Decimal("0.15")


def test_basis_returns_the_used_params_in_ranks_json_shape():
    assert rules.basis(RANKS_JSON) == {
        "bronze": {"emergencyFund": "1000.00"},
        "silver": {"maxApr": "8.000"},
        "gold": {"spendingMonths": 3},
        "platinum": {"coverBelowApr": "5.000"},
        "diamond": {"spendingMultiple": 1},
        "master": {"spendingMultiple": 3},
        "grandmaster": {"spendingMultiple": 10},
        "legend": {"spendingMultiple": 25, "preTaxDiscount": "0.15"},
    }


def test_load_follows_the_file(tmp_path):
    ranks = json.loads(RANKS_JSON.read_text())
    for rank in ranks:
        if rank["key"] == "bronze":
            rank["params"]["emergencyFund"] = "2500.00"
    path = tmp_path / "ranks.json"
    path.write_text(json.dumps(ranks))
    assert rules.load(path).emergency_fund == Decimal("2500.00")


def test_missing_param_raises(tmp_path):
    ranks = [r for r in json.loads(RANKS_JSON.read_text()) if r["key"] != "silver"]
    path = tmp_path / "ranks.json"
    path.write_text(json.dumps(ranks))
    with pytest.raises(ValueError, match="silver"):
        rules.load(path)
