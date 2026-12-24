"""The rank thresholds the SCF tests use, read from the app's own ranks.json.

The pipeline reads `backend/src/main/resources/ranks/ranks.json` directly (the file the backend
seeds `rank_definitions` from), so there is no copy to drift. Only the parameters an SCF test
uses are read; `basis` hands them back in the file's own shape for `peer_rank_basis`.
"""

import json
from dataclasses import dataclass
from decimal import Decimal
from pathlib import Path

SCALED_TO_SPENDING = ("diamond", "master", "grandmaster", "legend")

# rank key -> the params an SCF test reads. preTaxDiscount is stored on Legend but, as in the
# app, applies to Diamond through Legend.
USED_PARAMS = {
    "bronze": ("emergencyFund",),
    "silver": ("maxApr",),
    "gold": ("spendingMonths",),
    "platinum": ("coverBelowApr",),
    "diamond": ("spendingMultiple",),
    "master": ("spendingMultiple",),
    "grandmaster": ("spendingMultiple",),
    "legend": ("spendingMultiple", "preTaxDiscount"),
}


@dataclass(frozen=True)
class RankThresholds:
    emergency_fund: Decimal
    max_apr: Decimal  # percent
    spending_months: int
    cover_below_apr: Decimal  # percent
    spending_multiples: dict[str, int]  # diamond..legend -> years of spending
    pre_tax_discount: Decimal  # share taken off pre-tax retirement balances


def basis(path: Path | str) -> dict[str, dict]:
    """The params the SCF tests use, per rank, verbatim from ranks.json (decimals as strings)."""
    by_key = {rank["key"]: rank.get("params", {}) for rank in json.loads(Path(path).read_text())}
    out = {}
    for key, names in USED_PARAMS.items():
        if key not in by_key:
            raise ValueError(f"ranks.json has no {key} rank")
        missing = [n for n in names if n not in by_key[key]]
        if missing:
            raise ValueError(f"ranks.json {key} is missing {', '.join(missing)}")
        out[key] = {n: by_key[key][n] for n in names}
    return out


def load(path: Path | str) -> RankThresholds:
    """The thresholds in ranks.json. Money and rates are Decimals, read from the file's strings."""
    params = basis(path)
    return RankThresholds(
        emergency_fund=Decimal(str(params["bronze"]["emergencyFund"])),
        max_apr=Decimal(str(params["silver"]["maxApr"])),
        spending_months=int(params["gold"]["spendingMonths"]),
        cover_below_apr=Decimal(str(params["platinum"]["coverBelowApr"])),
        spending_multiples={k: int(params[k]["spendingMultiple"]) for k in SCALED_TO_SPENDING},
        pre_tax_discount=Decimal(str(params["legend"]["preTaxDiscount"])),
    )
