"""Writes the pipeline's results: the repeatable Flyway migration and a readable summary.

`R__peer_benchmarks.sql` empties and refills `peer_benchmarks` (rank shares, rank and savings
depth rows, percentile rows, and item rows) and `peer_rank_basis`, and upserts `peer_editions` (ADR 0032).
Flyway reruns it whenever its text changes, so the output is deterministic: the same rows always
produce the same file, and a new edition's diff shows only the numbers that moved.
"""

import json
from collections.abc import Iterable
from dataclasses import dataclass
from datetime import date
from decimal import Decimal
from pathlib import Path

from peerdata.groups import AGE_BANDS, HOUSEHOLD_TYPES
from peerdata.rows import ItemRow, PercentileRow
from peerdata.scf import LADDER, RANKS, DepthRow, SavingsRow, ShareRow

CENT = Decimal("0.01")
SHARE_PLACES = Decimal("0.00001")
ROWS_PER_INSERT = 1000

_BAND_ORDER = {band: i for i, band in enumerate([*AGE_BANDS, "all"])}
_TYPE_ORDER = {kind: i for i, kind in enumerate(HOUSEHOLD_TYPES)}
_RANK_ORDER = {rank: i for i, rank in enumerate(RANKS)}
_METRIC_ORDER = {"rank_share": 0, "net_worth": 1, "income_after_tax": 2}
_UNIT_ORDER = {"household": 0, "person": 1}
# Item metrics, after the 5C metrics; whole-household metrics have no item.
ITEM_METRICS = [
    "spending_mean",
    "debt_holder_share",
    "debt_holder_median",
    "debt_total",
    "debt_to_income",
    "payment_to_income",
    "payment_over_40_share",
    "saved_share",
    "asset",
    "home_ownership",
]
_ITEM_METRIC_ORDER = {metric: i for i, metric in enumerate(ITEM_METRICS)}
# Rows in dollars carry their source's `dollar_month`; shares and percents (the two ratios) don't.
DOLLAR_METRICS = frozenset({"spending_mean", "debt_holder_median", "debt_total", "asset"})

_COLUMNS = (
    "source, survey_year, dollar_month, unit, age_band, household_type, metric, item, "
    "percentile, rank, value, share, sample_size, households"
)


@dataclass(frozen=True, kw_only=True)
class Edition:
    source: str  # SCF | SIPP | CPS | CE
    survey_year: int
    dollar_month: date | None  # the CPI-U month its dollar rows were adjusted to


def _text(value: str) -> str:
    return "'" + str(value).replace("'", "''") + "'"


def _month(value: date | None) -> str:
    return "null" if value is None else _text(value.isoformat())


def money(value: Decimal) -> str:
    """Two places, never an exponent (`1E+7` -> `10000000.00`)."""
    return f"{Decimal(value).quantize(CENT):f}"


def share_text(value: float) -> str:
    """Five places, never an exponent, for numeric(6,5)."""
    return f"{Decimal(repr(float(value))).quantize(SHARE_PLACES):f}"


def _group_key(row) -> tuple:
    return (_UNIT_ORDER[row.unit], _BAND_ORDER[row.age_band], _TYPE_ORDER[row.household_type])


def _sorted_shares(rows: Iterable[ShareRow]) -> list[ShareRow]:
    return sorted(rows, key=lambda r: (r.source, *_group_key(r), _RANK_ORDER[r.rank]))


def _sorted_depths(rows: Iterable[DepthRow]) -> list[DepthRow]:
    return sorted(rows, key=lambda r: (r.source, *_group_key(r), _RANK_ORDER[r.rank], r.value))


def _sorted_savings(rows: Iterable[SavingsRow]) -> list[SavingsRow]:
    return sorted(
        rows,
        key=lambda r: (
            r.source,
            *_group_key(r),
            r.unit_saved,
            LADDER.index(r.rank),
            r.value,
        ),
    )


def _sorted_percentiles(rows: Iterable[PercentileRow]) -> list[PercentileRow]:
    return sorted(
        rows, key=lambda r: (_METRIC_ORDER[r.metric], r.source, *_group_key(r), r.percentile)
    )


def _sorted_items(rows: Iterable[ItemRow]) -> list[ItemRow]:
    return sorted(
        rows,
        key=lambda r: (
            _ITEM_METRIC_ORDER[r.metric],
            r.source,
            r.item or "",
            *_group_key(r),
            r.percentile or 0,
        ),
    )


def _share_tuple(row: ShareRow) -> str:
    return (
        f"({_text(row.source)}, {row.survey_year}, null, {_text(row.unit)}, "
        f"{_text(row.age_band)}, {_text(row.household_type)}, 'rank_share', null, null, "
        f"{_text(row.rank)}, null, {share_text(row.share)}, {row.sample_size}, {row.households})"
    )


def _depth_tuple(row: DepthRow) -> str:
    return (
        f"({_text(row.source)}, {row.survey_year}, null, {_text(row.unit)}, "
        f"{_text(row.age_band)}, {_text(row.household_type)}, 'rank_depth', null, null, "
        f"{_text(row.rank)}, {row.value}, {share_text(row.share)}, {row.sample_size}, "
        f"{row.households})"
    )


def _savings_tuple(row: SavingsRow) -> str:
    return (
        f"({_text(row.source)}, {row.survey_year}, null, {_text(row.unit)}, "
        f"{_text(row.age_band)}, {_text(row.household_type)}, 'savings_depth', "
        f"{_text(row.unit_saved)}, null, {_text(row.rank)}, {row.value}, {share_text(row.share)}, "
        f"{row.sample_size}, {row.households})"
    )


def _percentile_tuple(row: PercentileRow, dollar_month: date | None) -> str:
    return (
        f"({_text(row.source)}, {row.survey_year}, {_month(dollar_month)}, {_text(row.unit)}, "
        f"{_text(row.age_band)}, {_text(row.household_type)}, {_text(row.metric)}, null, "
        f"{row.percentile}, null, {money(row.value)}, null, {row.sample_size}, null)"
    )


def _or_null(value, to_text) -> str:
    return "null" if value is None else to_text(value)


def _item_tuple(row: ItemRow, dollar_month: date | None) -> str:
    month = dollar_month if row.metric in DOLLAR_METRICS else None
    return (
        f"({_text(row.source)}, {row.survey_year}, {_month(month)}, {_text(row.unit)}, "
        f"{_text(row.age_band)}, {_text(row.household_type)}, {_text(row.metric)}, "
        f"{_or_null(row.item, _text)}, {_or_null(row.percentile, str)}, null, "
        f"{_or_null(row.value, money)}, {_or_null(row.share, share_text)}, {row.sample_size}, null)"
    )


def _inserts(table: str, columns: str, tuples: list[str]) -> list[str]:
    """Multi-row inserts of at most ROWS_PER_INSERT rows each, one tuple per line."""
    out = []
    for start in range(0, len(tuples), ROWS_PER_INSERT):
        chunk = tuples[start : start + ROWS_PER_INSERT]
        out.append(f"insert into {table} ({columns}) values\n  " + ",\n  ".join(chunk) + ";")
    return out


def write_sql(
    share_rows: Iterable[ShareRow],
    percentile_rows: Iterable[PercentileRow],
    item_rows: Iterable[ItemRow],
    basis: dict[str, dict],
    editions: Iterable[Edition],
    path: Path | str,
    *,
    depth_rows: Iterable[DepthRow],
    savings_rows: Iterable[SavingsRow] = (),
    note: str | None = None,
) -> None:
    """Write `R__peer_benchmarks.sql`.

    `basis` is rank key -> the params the shares were computed with (iron included, `{}`), in
    the order to write. Percentile rows and dollar item rows (`DOLLAR_METRICS`) take their
    `dollar_month` from the edition of their source; rank shares and the other item rows (shares
    and percents) have none. Depth rows, then savings rows, follow the rank shares.
    `households` is written for those three, null for the rest. Every insert names `item`, null
    for rows without one. `note` adds a line to the header (fixture builds say so).
    """
    editions = sorted(editions, key=lambda e: e.source)
    months = {e.source: e.dollar_month for e in editions}

    benchmark_tuples = (
        [_share_tuple(r) for r in _sorted_shares(share_rows)]
        + [_depth_tuple(r) for r in _sorted_depths(depth_rows)]
        + [_savings_tuple(r) for r in _sorted_savings(savings_rows)]
        + [_percentile_tuple(r, months.get(r.source)) for r in _sorted_percentiles(percentile_rows)]
        + [_item_tuple(r, months.get(r.source)) for r in _sorted_items(item_rows)]
    )
    basis_tuples = [
        f"({_text(rank)}, {_text(json.dumps(params, sort_keys=True))})"
        for rank, params in basis.items()
    ]
    edition_tuples = [
        f"({_text(e.source)}, {e.survey_year}, {_month(e.dollar_month)}, 'epoch')" for e in editions
    ]

    header = [
        "-- Generated by tools/peer-data. Do not edit by hand.",
        "-- Regenerate: cd tools/peer-data && uv run python -m peerdata build",
        "-- (see tools/peer-data/README.md and METHODS.md; ADR 0032). Flyway reruns this",
        "-- repeatable migration whenever its contents change.",
    ]
    if note:
        header.append(f"-- {note}")

    parts = ["\n".join(header), "delete from peer_benchmarks;"]
    parts += _inserts("peer_benchmarks", _COLUMNS, benchmark_tuples)
    parts.append("delete from peer_rank_basis;")
    parts += _inserts("peer_rank_basis", "rank, params", basis_tuples)
    if edition_tuples:
        parts.append(
            "-- A first install starts loaded_at at the epoch (no notice); it changes only with a\n"
            "-- new survey year, so a rerun of the same edition doesn't show the notice again.\n"
            "insert into peer_editions (source, survey_year, dollar_month, loaded_at) values\n  "
            + ",\n  ".join(edition_tuples)
            + "\non conflict (source) do update set\n"
            "  survey_year = excluded.survey_year,\n"
            "  dollar_month = excluded.dollar_month,\n"
            "  loaded_at = case when peer_editions.survey_year <> excluded.survey_year\n"
            "    then now() else peer_editions.loaded_at end;"
        )
    Path(path).parent.mkdir(parents=True, exist_ok=True)
    Path(path).write_text("\n\n".join(parts) + "\n")


_SUMMARY_PERCENTILES = (1, 5, 10, 25, 50, 75, 90, 95, 99)
_METRIC_TITLES = {"net_worth": "Net worth", "income_after_tax": "After-tax income"}


def write_summary(rows: Iterable, path: Path | str, *, header: str = "") -> None:
    """A Markdown table per metric, one line per group, so editions diff readably.

    Rank shares show every rank's share. Percentile metrics show the main cut points in a table,
    then every group's p1-p99 on one line each. Item rows get a table per metric and item: the
    main cut points, the share, or the value per group.
    """
    rows = list(rows)
    items = _sorted_items(r for r in rows if isinstance(r, ItemRow))
    shares = _sorted_shares(r for r in rows if isinstance(r, ShareRow))
    cuts = _sorted_percentiles(r for r in rows if isinstance(r, PercentileRow))
    lines = ["# Peer benchmarks", ""]
    if header:
        lines += [header, ""]

    if shares:
        lines += ["## Rank shares (SCF)", ""]
        lines.append("| Unit | Age band | Type | n | " + " | ".join(RANKS) + " |")
        lines.append("| --- | --- | --- | ---: | " + " | ".join("---:" for _ in RANKS) + " |")
        for key, group in _groups(shares):
            by_rank = {r.rank: r.share for r in group}
            cells = [f"{by_rank[r] * 100:.1f}%" if r in by_rank else "" for r in RANKS]
            lines.append(f"| {' | '.join(key)} | {group[0].sample_size} | {' | '.join(cells)} |")
        lines.append("")

    for metric, title in _METRIC_TITLES.items():
        metric_rows = [r for r in cuts if r.metric == metric]
        if not metric_rows:
            continue
        first = metric_rows[0]
        lines += [f"## {title} ({first.source} {first.survey_year})", ""]
        lines.append(
            "| Unit | Age band | Type | n | "
            + " | ".join(f"p{p}" for p in _SUMMARY_PERCENTILES)
            + " |"
        )
        lines.append(
            "| --- | --- | --- | ---: | " + " | ".join("---:" for _ in _SUMMARY_PERCENTILES) + " |"
        )
        groups = list(_groups(metric_rows))
        for key, group in groups:
            by_p = {r.percentile: r.value for r in group}
            cells = [money(by_p[p]) if p in by_p else "" for p in _SUMMARY_PERCENTILES]
            lines.append(f"| {' | '.join(key)} | {group[0].sample_size} | {' | '.join(cells)} |")
        lines += ["", "Every cut point, p1 to p99:", ""]
        for key, group in groups:
            values = ", ".join(money(r.value) for r in group)
            lines.append(f"- {' / '.join(key)}: {values}")
        lines.append("")

    for (metric, item), group_rows in _by_metric_item(items):
        first = group_rows[0]
        name = f"{metric} · {item}" if item else metric
        lines += [f"## {name} ({first.source} {first.survey_year})", ""]
        if first.percentile is not None:
            lines.append(
                "| Unit | Age band | Type | n | "
                + " | ".join(f"p{p}" for p in _SUMMARY_PERCENTILES)
                + " |"
            )
            lines.append(
                "| --- | --- | --- | ---: | "
                + " | ".join("---:" for _ in _SUMMARY_PERCENTILES)
                + " |"
            )
            for key, group in _groups(group_rows):
                by_p = {r.percentile: r.value for r in group}
                cells = [money(by_p[p]) if p in by_p else "" for p in _SUMMARY_PERCENTILES]
                lines.append(
                    f"| {' | '.join(key)} | {group[0].sample_size} | {' | '.join(cells)} |"
                )
        else:
            label = "Share" if first.share is not None else "Value"
            lines.append(f"| Unit | Age band | Type | n | {label} |")
            lines.append("| --- | --- | --- | ---: | ---: |")
            for row in group_rows:
                cell = f"{row.share * 100:.1f}%" if row.share is not None else money(row.value)
                lines.append(
                    f"| {row.unit} | {row.age_band} | {row.household_type} | "
                    f"{row.sample_size} | {cell} |"
                )
        lines.append("")

    Path(path).parent.mkdir(parents=True, exist_ok=True)
    Path(path).write_text("\n".join(lines))


def _by_metric_item(rows: list[ItemRow]) -> Iterable[tuple[tuple[str, str | None], list]]:
    """Consecutive item rows of the same (metric, item); rows are already sorted."""
    current, group = None, []
    for row in rows:
        key = (row.metric, row.item)
        if key != current and group:
            yield current, group
            group = []
        current = key
        group.append(row)
    if group:
        yield current, group


def _groups(rows: list) -> Iterable[tuple[tuple[str, str, str], list]]:
    """Consecutive rows of the same (unit, age band, type); rows are already sorted."""
    current, group = None, []
    for row in rows:
        key = (row.unit, row.age_band, row.household_type)
        if key != current and group:
            yield current, group
            group = []
        current = key
        group.append(row)
    if group:
        yield current, group
