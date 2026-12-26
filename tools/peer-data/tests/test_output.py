import re
from datetime import date
from decimal import Decimal

from peerdata import output
from peerdata.rows import ItemRow, PercentileRow
from peerdata.scf import DepthRow, SavingsRow, ShareRow

BASIS = {"iron": {}, "bronze": {"emergencyFund": "1000.00"}, "gold": {"spendingMonths": 3}}
EDITIONS = [
    output.Edition(source="SCF", survey_year=2025, dollar_month=None),
    output.Edition(source="SIPP", survey_year=2025, dollar_month=date(2026, 11, 1)),
    output.Edition(source="CE", survey_year=2025, dollar_month=date(2026, 10, 1)),
]


def percentile(p: int, value: str, **kw) -> PercentileRow:
    fields = {
        "source": "SIPP",
        "survey_year": 2025,
        "unit": "household",
        "age_band": "35_44",
        "household_type": "couple",
        "metric": "net_worth",
        "percentile": p,
        "value": Decimal(value),
        "sample_size": 250,
    } | kw
    return PercentileRow(**fields)


def share(rank: str, value: float, **kw) -> ShareRow:
    fields = {
        "survey_year": 2025,
        "age_band": "35_44",
        "household_type": "couple",
        "rank": rank,
        "share": value,
        "sample_size": 400,
        "households": 120,
    } | kw
    return ShareRow(**fields)


def depth(rank: str, value: int, share_: float, **kw) -> DepthRow:
    fields = {
        "survey_year": 2025,
        "age_band": "35_44",
        "household_type": "couple",
        "rank": rank,
        "value": value,
        "share": share_,
        "households": 37,
        "sample_size": 400,
    } | kw
    return DepthRow(**fields)


def item(metric: str, item_key: str | None, **kw) -> ItemRow:
    fields = {
        "source": "CE",
        "survey_year": 2025,
        "unit": "household",
        "age_band": "35_44",
        "household_type": "couple",
        "metric": metric,
        "item": item_key,
        "percentile": None,
        "value": None,
        "share": None,
        "sample_size": 300,
    } | kw
    return ItemRow(**fields)


def benchmark_tuples(sql: str) -> list[str]:
    """The value tuples of the peer_benchmarks inserts."""
    body = sql.split("delete from peer_benchmarks;", 1)[1].split("delete from peer_rank_basis;")[0]
    return re.findall(r"^\s*\((.*)\)[,;]$", body, flags=re.MULTILINE)


def test_write_sql_round_trip(tmp_path):
    path = tmp_path / "R__peer_benchmarks.sql"
    rows = [percentile(1, "-12000.5E0"), percentile(2, "1E+7")]
    output.write_sql([share("bronze", 0.123456)], rows, [], BASIS, EDITIONS, path, depth_rows=[])
    sql = path.read_text()

    assert "delete from peer_benchmarks;" in sql
    tuples = benchmark_tuples(sql)
    assert len(tuples) == 3
    assert "E" not in "".join(tuples).replace("SCF", "").replace("SIPP", "")
    assert "-12000.50" in sql
    assert "10000000.00" in sql
    assert "0.12346" in sql  # shares as fixed decimals, 5 places
    assert "'2026-11-01'" in sql


def test_editions_loaded_at_only_on_new_year(tmp_path):
    path = tmp_path / "R__peer_benchmarks.sql"
    output.write_sql([], [percentile(1, "5")], [], BASIS, EDITIONS, path, depth_rows=[])
    sql = " ".join(path.read_text().split())

    assert "on conflict (source) do update set" in sql
    # A first install isn't an update: new rows start at the epoch so no notice shows.
    values = sql.split("insert into peer_editions")[1].split("on conflict")[0]
    assert "'epoch'" in values
    assert "now()" not in values
    assert (
        "loaded_at = case when peer_editions.survey_year <> excluded.survey_year"
        " then now() else peer_editions.loaded_at end"
    ) in sql


def test_rows_are_written_in_a_fixed_order(tmp_path):
    a, b = tmp_path / "a.sql", tmp_path / "b.sql"
    rows = [percentile(2, "20"), percentile(1, "10", age_band="under_35"), percentile(1, "10")]
    shares = [share("silver", 0.5), share("bronze", 0.6)]
    output.write_sql(shares, rows, [], BASIS, EDITIONS, a, depth_rows=[])
    output.write_sql(
        list(reversed(shares)), list(reversed(rows)), [], BASIS, EDITIONS, b, depth_rows=[]
    )

    assert a.read_text() == b.read_text()
    tuples = benchmark_tuples(a.read_text())
    assert "'bronze'" in tuples[0] and "'silver'" in tuples[1]
    assert "'under_35'" in tuples[2]  # under_35 before 35_44
    assert tuples[3].count("'35_44'") == 1 and ", 1, null, 10.00," in tuples[3]


def test_basis_and_strings_are_quoted(tmp_path):
    path = tmp_path / "R__peer_benchmarks.sql"
    output.write_sql([], [], [], {"bronze": {"note": "it's"}}, EDITIONS, path, depth_rows=[])
    sql = path.read_text()

    assert """('bronze', '{"note": "it''s"}')""" in sql


def test_header_says_generated(tmp_path):
    path = tmp_path / "R__peer_benchmarks.sql"
    output.write_sql(
        [],
        [],
        [],
        BASIS,
        EDITIONS,
        path,
        depth_rows=[],
        note="fixture data, not real survey numbers",
    )
    head = path.read_text().splitlines()[:6]

    assert any("Generated" in line for line in head)
    assert any("python -m peerdata build" in line for line in head)
    assert any("fixture data, not real survey numbers" in line for line in head)


def test_summary_has_a_table_per_metric(tmp_path):
    path = tmp_path / "summary.md"
    rows = [percentile(p, str(p * 100)) for p in range(1, 100)] + [share("bronze", 0.25)]
    output.write_summary(rows, path)
    text = path.read_text()

    assert "## Rank shares" in text
    assert "## Net worth" in text
    assert "| 35_44 | couple |" in text
    assert "5000.00" in text  # p50
    assert "25.0%" in text


def test_write_sql_item_rows(tmp_path):
    path = tmp_path / "R__peer_benchmarks.sql"
    items = [
        item("spending_mean", "groceries", value=Decimal("1E+3")),
        item("debt_holder_share", "card", source="SCF", share=0.456789),
    ]
    output.write_sql(
        [share("bronze", 0.5)], [percentile(1, "5")], items, BASIS, EDITIONS, path, depth_rows=[]
    )
    sql = path.read_text()

    assert "metric, item, percentile" in sql  # item is in every insert's column list
    tuples = benchmark_tuples(sql)
    assert len(tuples) == 4
    spending = next(t for t in tuples if "'spending_mean'" in t)
    holders = next(t for t in tuples if "'debt_holder_share'" in t)
    # Dollar rows carry their source's dollar month; shares have none.
    assert spending == (
        "'CE', 2025, '2026-10-01', 'household', '35_44', 'couple', 'spending_mean', "
        "'groceries', null, null, 1000.00, null, 300, null"
    )
    assert holders == (
        "'SCF', 2025, null, 'household', '35_44', 'couple', 'debt_holder_share', "
        "'card', null, null, null, 0.45679, 300, null"
    )
    # The old rows name no item.
    assert "'rank_share', null, null, 'bronze'" in sql
    assert "'net_worth', null, 1, null, 5.00" in sql


def test_dollar_metrics_get_a_dollar_month_and_ratios_do_not(tmp_path):
    path = tmp_path / "R__peer_benchmarks.sql"
    editions = [output.Edition(source="SCF", survey_year=2025, dollar_month=date(2026, 10, 1))]
    items = [
        item("debt_total", None, source="SCF", percentile=50, value=Decimal(100)),
        item("asset", "cash", source="SCF", percentile=50, value=Decimal(100)),
        item("debt_holder_median", "auto", source="SCF", value=Decimal(100)),
        item("debt_to_income", None, source="SCF", percentile=50, value=Decimal(35)),
        item("saved_share", None, source="SCF", share=0.5),
    ]
    output.write_sql([share("bronze", 0.5)], [], items, BASIS, editions, path, depth_rows=[])
    by_metric = {t.split(", ")[6]: t for t in benchmark_tuples(path.read_text())}

    for metric in ("'debt_total'", "'asset'", "'debt_holder_median'"):
        assert "'2026-10-01'" in by_metric[metric], metric
    for metric in ("'debt_to_income'", "'saved_share'", "'rank_share'"):
        assert by_metric[metric].split(", ")[2] == "null", metric


def test_summary_lists_item_rows(tmp_path):
    path = tmp_path / "summary.md"
    rows = [
        item("spending_mean", "groceries", value=Decimal("812.34")),
        item("debt_holder_share", "card", source="SCF", share=0.25),
        *(
            item("asset", "cash", source="SCF", percentile=p, value=Decimal(p * 10))
            for p in range(1, 100)
        ),
    ]
    output.write_summary(rows, path)
    text = path.read_text()

    assert "spending_mean" in text and "groceries" in text and "812.34" in text
    assert "debt_holder_share" in text and "25.0%" in text
    assert "asset" in text and "cash" in text and "500.00" in text  # p50


def test_depth_rows_and_household_counts_are_written(tmp_path):
    path = tmp_path / "R__peer_benchmarks.sql"
    depths = [depth("legend", 26, 0.01234), depth("gold", 4, 0.5), depth("gold", 3, 0.6)]
    output.write_sql(
        [share("bronze", 0.5)], [percentile(1, "5")], [], BASIS, EDITIONS, path, depth_rows=depths
    )
    sql = path.read_text()
    assert "percentile, rank, value, share, sample_size, households)" in sql
    tuples = benchmark_tuples(sql)
    assert (
        "'SCF', 2025, null, 'household', '35_44', 'couple', 'rank_share', null, null, "
        "'bronze', null, 0.50000, 400, 120"
    ) in tuples
    assert (
        "'SCF', 2025, null, 'household', '35_44', 'couple', 'rank_depth', null, null, "
        "'gold', 3, 0.60000, 400, 37"
    ) in tuples
    # Depth follows the shares, sorted by group, rank, then value; others write null.
    kinds = [t.split(", ")[6] for t in tuples]
    assert kinds == ["'rank_share'"] + ["'rank_depth'"] * 3 + ["'net_worth'"]
    depth_values = [t.split(", ")[9:11] for t in tuples if "'rank_depth'" in t]
    assert depth_values == [["'gold'", "3"], ["'gold'", "4"], ["'legend'", "26"]]
    assert all(t.endswith(", null") for t in tuples if "'net_worth'" in t)


def test_savings_rows_are_written_with_their_unit(tmp_path):
    path = tmp_path / "R__peer_benchmarks.sql"
    kind = {"survey_year": 2025, "age_band": "35_44", "household_type": "couple"}
    counts = {"share": 0.0123, "households": 9, "sample_size": 400}
    rows = [
        SavingsRow(rank="silver", unit_saved="years", value=6, **kind, **counts),
        SavingsRow(rank="iron", unit_saved="years", value=6, **kind, **counts),
    ]
    output.write_sql([], [], [], BASIS, EDITIONS, path, depth_rows=[], savings_rows=rows)

    iron, silver = benchmark_tuples(path.read_text())
    assert silver == (
        "'SCF', 2025, null, 'household', '35_44', 'couple', 'savings_depth', "
        "'years', null, 'silver', 6, 0.01230, 400, 9"
    )
    assert iron == silver.replace("'silver'", "'iron'")
