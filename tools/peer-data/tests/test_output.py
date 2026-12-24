import re
from datetime import date
from decimal import Decimal

from peerdata import output
from peerdata.rows import PercentileRow
from peerdata.scf import ShareRow

BASIS = {"iron": {}, "bronze": {"emergencyFund": "1000.00"}, "gold": {"spendingMonths": 3}}
EDITIONS = [
    output.Edition(source="SCF", survey_year=2025, dollar_month=None),
    output.Edition(source="SIPP", survey_year=2025, dollar_month=date(2026, 11, 1)),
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
    } | kw
    return ShareRow(**fields)


def benchmark_tuples(sql: str) -> list[str]:
    """The value tuples of the peer_benchmarks inserts."""
    body = sql.split("delete from peer_benchmarks;", 1)[1].split("delete from peer_rank_basis;")[0]
    return re.findall(r"^\s*\((.*)\)[,;]$", body, flags=re.MULTILINE)


def test_write_sql_round_trip(tmp_path):
    path = tmp_path / "R__peer_benchmarks.sql"
    rows = [percentile(1, "-12000.5E0"), percentile(2, "1E+7")]
    output.write_sql([share("bronze", 0.123456)], rows, BASIS, EDITIONS, path)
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
    output.write_sql([], [percentile(1, "5")], BASIS, EDITIONS, path)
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
    output.write_sql(shares, rows, BASIS, EDITIONS, a)
    output.write_sql(list(reversed(shares)), list(reversed(rows)), BASIS, EDITIONS, b)

    assert a.read_text() == b.read_text()
    tuples = benchmark_tuples(a.read_text())
    assert "'bronze'" in tuples[0] and "'silver'" in tuples[1]
    assert "'under_35'" in tuples[2]  # under_35 before 35_44
    assert tuples[3].count("'35_44'") == 1 and ", 1, null, 10.00," in tuples[3]


def test_basis_and_strings_are_quoted(tmp_path):
    path = tmp_path / "R__peer_benchmarks.sql"
    output.write_sql([], [], {"bronze": {"note": "it's"}}, EDITIONS, path)
    sql = path.read_text()

    assert """('bronze', '{"note": "it''s"}')""" in sql


def test_header_says_generated(tmp_path):
    path = tmp_path / "R__peer_benchmarks.sql"
    output.write_sql([], [], BASIS, EDITIONS, path, note="fixture data, not real survey numbers")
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
