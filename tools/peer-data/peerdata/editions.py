"""Spots a newer survey edition on each source's public data page.

`editions.json` holds the newest survey year already built, per source:
`{"SCF": 2025, "SIPP": 2025, "CPS": 2026, "CE": 2025}`. `check` compares it with the newest
year each page links. The scheduled GitHub Action opens an issue per new source; updating
`editions.json` is a human step in the update PR.
"""

import json
import re
import urllib.request

USER_AGENT = "peer-data-pipeline/0.1"

# Each source's data page, and the link pattern whose capture group is an edition's year.
PAGES = {
    "SCF": "https://www.federalreserve.gov/econres/scfindex.htm",
    "SIPP": "https://www.census.gov/programs-surveys/sipp/data/datasets.html",
    "CPS": "https://www.census.gov/data/datasets/time-series/demo/cps/cps-asec.html",
    # The PUMD overview (cex/pumd.htm) links no files or years; the data page does.
    "CE": "https://www.bls.gov/cex/pumd_data.htm",
}
PATTERNS = {
    "SCF": re.compile(r"/econres/files/scfp?(20\d\d)"),  # scf2025s.zip, scfp2025excel.zip
    "SIPP": re.compile(r"sipp/data/datasets\.(20\d\d)\.html"),
    "CPS": re.compile(r"cps-asec\.(20\d\d)\.html"),
    # Two-digit years, csv/ folder only (2022 on; older years sit in comma/ and include 1980s-90s).
    "CE": re.compile(r"/cex/pumd/data/csv/intrvw(\d\d)\.zip"),
}


def _four_digits(year: int) -> int:
    return 2000 + year if year < 100 else year


def latest_year(source: str, html: str) -> int:
    years = [_four_digits(int(y)) for y in PATTERNS[source].findall(html)]
    if not years:
        raise ValueError(f"{source}: no edition year found on its page (did the page change?)")
    return max(years)


def check(pages: dict[str, str], seen: dict) -> list[str]:
    """Sources whose page links a newer year than `seen`, in the order of `pages`."""
    return [s for s, html in pages.items() if latest_year(s, html) > seen[s]]


def fetch_pages() -> dict[str, str]:
    """Each page's HTML. Any network or HTTP error propagates, so the command fails loudly."""
    pages = {}
    for source, url in PAGES.items():
        request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
        with urllib.request.urlopen(request, timeout=60) as response:
            pages[source] = response.read().decode("utf-8", errors="replace")
    return pages


def run(seen_path) -> list[str]:
    return check(fetch_pages(), json.loads(seen_path.read_text()))
