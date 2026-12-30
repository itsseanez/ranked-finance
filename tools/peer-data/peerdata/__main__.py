"""`uv run python -m peerdata download`, `editions`, and `uv run python -m peerdata build [--fixtures]`."""

import argparse
import json
from datetime import date
from pathlib import Path

from peerdata import ce, cpi, cps, download, editions, output, rules, scf, sipp

HERE = Path(__file__).resolve().parent.parent  # tools/peer-data
REPO = HERE.parent.parent
RANKS_JSON = REPO / "backend/src/main/resources/ranks/ranks.json"
MIGRATION = REPO / "backend/src/main/resources/db/migration/R__peer_benchmarks.sql"
SUMMARY = HERE / "output/summary.md"
EDITIONS = HERE / "editions.json"
RAW = HERE / "raw"
FIXTURES = HERE / "tests/fixtures"

# The fixtures hold a handful of households, far under the real minimums (100 and 200), so a
# fixture build lowers them to get any rows at all. Never used for real data.
FIXTURE_MIN_SHARE_SAMPLE = 2
FIXTURE_MIN_PERCENTILE_SAMPLE = 4
FIXTURE_MIN_CE_SAMPLE = 1  # the CE fixture has a handful of consumer units across all groups
FIXTURE_NOTE = "Built with --fixtures: fixture data, not real survey numbers."

SIPP_WEALTH_MONTHS = [date(2024, 12, 1)]  # SIPP 2025 net worth is as of December 31, 2024
CPS_INCOME_MONTHS = [date(2025, m, 1) for m in range(1, 13)]  # CPS ASEC 2026: calendar 2025
CE_SPENDING_MONTHS = CPS_INCOME_MONTHS  # CE 2025: spending in calendar 2025
# SCF 2025 dollars are as of the 2025 interviews (debts and assets at the interview).
SCF_DOLLAR_MONTHS = CPS_INCOME_MONTHS


def _one_csv(folder: Path) -> Path:
    found = sorted(p for p in folder.iterdir() if p.suffix.lower() == ".csv")
    if len(found) != 1:
        raise SystemExit(f"expected one CSV in {folder}, found {len(found)}")
    return found[0]


def full_basis(ranks_json: Path) -> dict[str, dict]:
    """One entry per rank in ranks.json, in ladder order: the params the SCF tests used, or
    `{}` for a rank they don't test (Iron)."""
    used = rules.basis(ranks_json)
    return {rank["key"]: used.get(rank["key"], {}) for rank in json.loads(ranks_json.read_text())}


def _factor(series, months: list[date], to_month: date, label: str, notes: list[str]) -> float:
    have = cpi.published(series, months)
    if not have:
        raise SystemExit(f"no CPI-U value for any {label} month")
    skipped = [m.strftime("%B %Y") for m in months if m not in have]
    if skipped:
        notes.append(f"{label}: CPI-U has no value for {', '.join(skipped)}; averaged the rest.")
    return cpi.factor(series, have, to_month)


def build(fixtures: bool) -> None:
    if fixtures:
        scf_summary, scf_full = FIXTURES / "scf_small.csv", None
        sipp_path, cps_path = FIXTURES / "sipp_small.csv", FIXTURES / "cps_small"
        cpi_path = FIXTURES / "cpi_small.csv"
        ce_paths = download.ce_files(FIXTURES / "ce_small")
        share_min = {"min_sample": FIXTURE_MIN_SHARE_SAMPLE}
        percentile_min = {"min_sample": FIXTURE_MIN_PERCENTILE_SAMPLE}
        item_min = {
            "min_share": FIXTURE_MIN_SHARE_SAMPLE,
            "min_percentile": FIXTURE_MIN_PERCENTILE_SAMPLE,
        }
        ce_min = {"min_sample": FIXTURE_MIN_CE_SAMPLE}
    else:
        paths = download.raw_paths(RAW)
        scf_summary, scf_full = _one_csv(paths["scf_summary"]), paths["scf_full"]
        sipp_path, cps_path, cpi_path = paths["sipp"], paths["cps"], paths["cpi"]
        ce_paths = download.ce_files(paths["ce"])
        share_min, percentile_min, item_min, ce_min = {}, {}, {}, {}

    series = cpi.read(cpi_path)
    to_month = cpi.latest_month(series)
    notes: list[str] = []
    sipp_factor = _factor(series, SIPP_WEALTH_MONTHS, to_month, "SIPP net worth", notes)
    cps_factor = _factor(series, CPS_INCOME_MONTHS, to_month, "CPS income", notes)
    ce_factor = _factor(series, CE_SPENDING_MONTHS, to_month, "CE spending", notes)
    scf_factor = _factor(series, SCF_DOLLAR_MONTHS, to_month, "SCF debts and assets", notes)

    thresholds = rules.load(RANKS_JSON)
    scf_df = scf.load(scf_summary, scf_full)
    shares = scf.share_rows(scf_df, thresholds, scf.SURVEY_YEAR, **share_min)
    depths = scf.depth_rows(scf_df, thresholds, scf.SURVEY_YEAR, **share_min)
    savings = scf.savings_rows(scf_df, thresholds, scf.SURVEY_YEAR, **share_min)
    percentiles = sipp.percentile_rows(sipp_path, sipp_factor, **percentile_min)
    percentiles += cps.percentile_rows(cps_path, cps_factor, **percentile_min)
    items = scf.item_rows(scf_df, cpi_factor=scf_factor, **item_min)
    ce_df = ce.load(ce_paths["fmli"], ce_paths["mtbi"], memi_paths=ce_paths["memi"])
    items += ce.spending_rows(ce_df, cpi_factor=ce_factor, **ce_min)
    editions = [
        # SCF rank shares and ratios aren't adjusted; its dollar rows (debts, assets) are.
        output.Edition(source="SCF", survey_year=scf.SURVEY_YEAR, dollar_month=to_month),
        output.Edition(source="SIPP", survey_year=sipp.SURVEY_YEAR, dollar_month=to_month),
        output.Edition(source="CPS", survey_year=cps.SURVEY_YEAR, dollar_month=to_month),
        output.Edition(source="CE", survey_year=ce.SURVEY_YEAR, dollar_month=to_month),
    ]

    note = FIXTURE_NOTE if fixtures else None
    output.write_sql(
        shares,
        percentiles,
        items,
        full_basis(RANKS_JSON),
        editions,
        MIGRATION,
        depth_rows=depths,
        savings_rows=savings,
        note=note,
    )
    sources = (
        f"SCF {scf.SURVEY_YEAR} rank shares, debts, and assets; SIPP {sipp.SURVEY_YEAR} net "
        f"worth; CPS ASEC {cps.SURVEY_YEAR} after-tax income; BLS Consumer Expenditure Survey "
        f"{ce.SURVEY_YEAR} spending. Dollars adjusted with CPI-U to {to_month:%B %Y}."
    )
    header = [sources, *notes]
    if note:
        header.insert(0, f"**{note}**")
    output.write_summary([*shares, *percentiles, *items], SUMMARY, header="\n\n".join(header))
    count = len(shares) + len(depths) + len(savings) + len(percentiles) + len(items)
    print(f"Wrote {count} rows to {MIGRATION.relative_to(REPO)}")
    print(f"Wrote {SUMMARY.relative_to(REPO)}")


def main(argv: list[str] | None = None) -> None:
    parser = argparse.ArgumentParser(prog="python -m peerdata")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("download", help="fetch the survey files and CPI-U into raw/")
    commands.add_parser("editions", help="print each source with a newer survey edition")
    build_parser = commands.add_parser("build", help="write the migration and output/summary.md")
    build_parser.add_argument(
        "--fixtures",
        action="store_true",
        help="build from tests/fixtures with lowered group minimums (not real numbers)",
    )
    args = parser.parse_args(argv)
    if args.command == "download":
        download.download(RAW, date.today())
    elif args.command == "editions":
        for source in editions.run(EDITIONS):
            print(source)
    else:
        build(args.fixtures)


if __name__ == "__main__":
    main()
