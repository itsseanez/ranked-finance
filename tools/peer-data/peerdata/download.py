"""Fetches the public survey files and the CPI-U series into `raw/` (git-ignored).

Each archive is unzipped into its own folder. Nothing downloaded is ever run: the files are
only read as data (CSV, and the SCF's Stata file, which pandas reads and this writes back out
as a CSV of the columns the pipeline uses). The requests carry a plain User-Agent that names
no person; no source asks for a contact. Set `PEERDATA_BLS_KEY` to use a BLS registration key
(optional; the public API needs none for one series).
"""

import json
import os
import shutil
import urllib.error
import urllib.request
import zipfile
from datetime import date
from pathlib import Path

import pandas as pd

from peerdata import scf

USER_AGENT = "peer-data-pipeline/0.1"

SCF_SUMMARY_URL = "https://www.federalreserve.gov/econres/files/scfp2025excel.zip"
# The full public dataset has no CSV version; the Stata one is read with pandas.
SCF_FULL_URL = "https://www.federalreserve.gov/econres/files/scf2025s.zip"
SIPP_URL = "https://www2.census.gov/programs-surveys/sipp/data/datasets/2025/pu2025_csv.zip"
CPS_URL = "https://www2.census.gov/programs-surveys/cps/datasets/2026/march/asecpub26csv.zip"
BLS_URL = "https://api.bls.gov/publicAPI/v2/timeseries/data/"
# BLS Consumer Expenditure Surveys, 2025 Interview PUMD, CSV (www.bls.gov/cex/pumd_data.htm).
CE_URL = "https://www.bls.gov/cex/pumd/data/csv/intrvw25.zip"
CE_KINDS = ("fmli", "mtbi", "memi")  # CU characteristics, expenditures, members
CPI_SERIES = "CUUR0000SA0"  # CPI-U, U.S. city average, all items, not seasonally adjusted
CPI_FIRST_YEAR = 2024  # SIPP wealth is as of December 2024

ARCHIVES = {
    "scf_summary": SCF_SUMMARY_URL,
    "scf_full": SCF_FULL_URL,
    "sipp": SIPP_URL,
    "cps": CPS_URL,
}


def raw_paths(raw: Path) -> dict[str, Path]:
    """Where `build` reads each input from, under `raw`."""
    return {
        "scf_summary": raw / "scf_summary",  # the one CSV in it (SCFP2025.csv)
        "scf_full": raw / "scf_full" / "p25i6_x.csv",
        "sipp": raw / "sipp" / "pu2025.csv",
        "cps": raw / "cps",
        "cpi": raw / "cpi" / "cpi_u.csv",
        "ce": raw / "ce",  # the unzipped Interview files, in any subfolder (see ce_files)
    }


def ce_files(folder: Path) -> dict[str, list[Path]]:
    """The CE Interview `FMLI`, `MTBI`, and `MEMI` CSVs under `folder`, by kind, sorted by name.

    Names are matched case-insensitively by prefix (`fmli251x.csv`, `fmli252.csv`, ...), in any
    subfolder, since BLS's zip holds an `intrvw25/` folder. Other files (`ITBI`, `ITII`) are
    ignored. A kind with no file raises, naming it.
    """
    found = sorted(
        (p for p in folder.rglob("*") if p.suffix.lower() == ".csv"), key=lambda p: p.name.lower()
    )
    files = {kind: [p for p in found if p.name.lower().startswith(kind)] for kind in CE_KINDS}
    missing = [kind for kind, paths in files.items() if not paths]
    if missing:
        raise FileNotFoundError(
            f"no CE {', '.join(missing)} files under {folder}; see README.md (CE download)"
        )
    return files


def _request(url: str, data: bytes | None = None) -> urllib.request.Request:
    headers = {"User-Agent": USER_AGENT}
    if data is not None:
        headers["Content-Type"] = "application/json"
    return urllib.request.Request(url, data=data, headers=headers)


def _fetch(url: str, dest: Path) -> None:
    part = dest.with_suffix(dest.suffix + ".part")
    with urllib.request.urlopen(_request(url), timeout=60) as response, part.open("wb") as out:
        shutil.copyfileobj(response, out, length=1 << 20)
    part.replace(dest)


def _unzip(archive: Path, folder: Path) -> None:
    """Extract into `folder`. zipfile drops absolute paths and `..` from member names."""
    with zipfile.ZipFile(archive) as zf:
        zf.extractall(folder)


def _scf_full_csv(folder: Path, dest: Path) -> None:
    """The Stata full dataset's `Y1` and `X` columns the SCF step reads, as a CSV."""
    found = sorted(folder.rglob("*.dta"))
    if len(found) != 1:
        raise ValueError(f"expected one .dta file in {folder}, found {len(found)}")
    with pd.read_stata(found[0], iterator=True) as reader:
        names = list(reader.variable_labels())
    by_upper = {n.upper(): n for n in names}
    wanted = ["Y1", *scf.x_columns()]
    missing = [c for c in wanted if c not in by_upper]
    if missing:
        raise ValueError(f"{found[0].name} is missing columns: {', '.join(missing)}")
    df = pd.read_stata(found[0], columns=[by_upper[c] for c in wanted], convert_categoricals=False)
    df.columns = [c.upper() for c in df.columns]
    df.to_csv(dest, index=False)


def bls_rows(body: str) -> list[tuple[date, str]]:
    """(month, value) from a BLS API response, oldest first. Annual averages (M13) and months
    BLS didn't publish (value "-") are left out."""
    parsed = json.loads(body)
    if parsed.get("status") != "REQUEST_SUCCEEDED":
        raise ValueError(f"BLS API: {parsed.get('status')} {parsed.get('message')}")
    rows = []
    for item in parsed["Results"]["series"][0]["data"]:
        period = item["period"]
        if not period.startswith("M") or period == "M13":
            continue
        try:
            float(item["value"])
        except ValueError:
            continue
        rows.append((date(int(item["year"]), int(period[1:]), 1), item["value"]))
    return sorted(rows)


def _cpi(dest: Path, today: date) -> None:
    payload = {
        "seriesid": [CPI_SERIES],
        "startyear": str(CPI_FIRST_YEAR),
        "endyear": str(today.year),
    }
    key = os.environ.get("PEERDATA_BLS_KEY")
    if key:
        payload["registrationkey"] = key
    request = _request(BLS_URL, json.dumps(payload).encode())
    with urllib.request.urlopen(request, timeout=60) as response:
        rows = bls_rows(response.read().decode())
    lines = ["month,value", *(f"{m.isoformat()},{v}" for m, v in rows)]
    dest.write_text("\n".join(lines) + "\n")


def download(raw: Path, today: date) -> None:
    """Fetch every source into `raw`, one folder each."""
    for name, url in ARCHIVES.items():
        folder = raw / name
        folder.mkdir(parents=True, exist_ok=True)
        archive = raw / f"{name}.zip"
        print(f"Downloading {url}")
        _fetch(url, archive)
        _unzip(archive, folder)
        archive.unlink()
    paths = raw_paths(raw)
    print("Writing the SCF full dataset's columns as CSV")
    _scf_full_csv(raw / "scf_full", paths["scf_full"])
    print(f"Downloading CPI-U ({CPI_SERIES}) from the BLS API")
    paths["cpi"].parent.mkdir(parents=True, exist_ok=True)
    _cpi(paths["cpi"], today)
    _ce(raw)


def _ce(raw: Path) -> None:
    """The CE Interview zip into `raw/ce/`. bls.gov may refuse scripted requests (HTTP 403);
    then this says how to fetch the zip by hand, after every other source is in place."""
    folder = raw_paths(raw)["ce"]
    folder.mkdir(parents=True, exist_ok=True)
    archive = raw / "ce.zip"
    print(f"Downloading {CE_URL}")
    try:
        _fetch(CE_URL, archive)
    except urllib.error.HTTPError as error:
        raise SystemExit(
            f"bls.gov refused the CE download ({error.code}). Download {CE_URL} in a browser and "
            f"unzip it into {folder} (see README.md, CE download); every other source is in place."
        ) from None
    _unzip(archive, folder)
    archive.unlink()
    ce_files(folder)  # fail now, not at build, if the zip's layout changed
