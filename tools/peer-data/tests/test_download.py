import json
from datetime import date

import pytest

from peerdata import download


def test_bls_rows_skip_annual_averages_and_missing_months():
    body = {
        "status": "REQUEST_SUCCEEDED",
        "Results": {
            "series": [
                {
                    "seriesID": "CUUR0000SA0",
                    "data": [
                        {"year": "2025", "period": "M11", "value": "324.122"},
                        {"year": "2025", "period": "M10", "value": "-"},
                        {"year": "2025", "period": "M13", "value": "322.0"},
                        {"year": "2024", "period": "M12", "value": "315.605"},
                    ],
                }
            ]
        },
    }
    assert download.bls_rows(json.dumps(body)) == [
        (date(2024, 12, 1), "315.605"),
        (date(2025, 11, 1), "324.122"),
    ]


def test_every_source_lands_in_its_own_raw_folder(tmp_path):
    paths = download.raw_paths(tmp_path)
    folders = {p.relative_to(tmp_path).parts[0] for p in paths.values()}
    assert len(folders) == len(paths)
    assert "@" not in download.USER_AGENT


def test_ce_files_found_by_prefix_in_any_subfolder(tmp_path):
    # BLS's zip holds an intrvw25/ folder; the first quarter's files end in "x".
    folder = tmp_path / "ce" / "intrvw25"
    folder.mkdir(parents=True)
    for name in ["fmli251x.csv", "FMLI252.csv", "mtbi251x.csv", "memi251x.csv", "itbi251x.csv"]:
        (folder / name).write_text("NEWID\n")
    files = download.ce_files(tmp_path / "ce")
    assert [p.name for p in files["fmli"]] == ["fmli251x.csv", "FMLI252.csv"]
    assert [p.name for p in files["mtbi"]] == ["mtbi251x.csv"]
    assert [p.name for p in files["memi"]] == ["memi251x.csv"]


def test_ce_files_missing_kind_fails_loudly(tmp_path):
    (tmp_path / "fmli251x.csv").write_text("NEWID\n")
    (tmp_path / "mtbi251x.csv").write_text("NEWID\n")
    with pytest.raises(FileNotFoundError, match="memi"):
        download.ce_files(tmp_path)
