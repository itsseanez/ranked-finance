"""Spots a newer survey edition on each source's public data page.

`editions.json` holds the newest survey year already built, per source:
`{"SCF": 2025, "SIPP": 2025, "CPS": 2026, "CE": 2025}`. `check` compares it with the newest
year each page links. The scheduled GitHub Action opens an issue per new source; updating
`editions.json` is a human step in the update PR.

Each page is fetched on its own: a page that can't be reached (bls.gov refuses some scripted
requests) is a warning, and the other sources are still checked. A page that loads but shows no
edition year still fails, since that means the pattern needs updating.
"""

import json
import re
import sys
import urllib.error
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


def _fetch_page(url: str) -> str:
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(request, timeout=60) as response:
        return response.read().decode("utf-8", errors="replace")


def _reason(error: OSError) -> str:
    if isinstance(error, urllib.error.HTTPError):
        return f"HTTP {error.code}"
    if isinstance(error, urllib.error.URLError):
        return str(error.reason)
    return str(error) or type(error).__name__


def fetch_pages() -> tuple[dict[str, str], dict[str, str]]:
    """(each reachable page's HTML, the reason per source whose page couldn't be fetched)."""
    pages, unreachable = {}, {}
    for source, url in PAGES.items():
        try:
            pages[source] = _fetch_page(url)
        except OSError as error:  # URLError, HTTPError, and timeouts are all OSErrors
            unreachable[source] = _reason(error)
    return pages, unreachable


def warning(source: str, reason: str) -> str:
    return (
        f"warning: could not reach the {source} editions page ({reason}); "
        f"check {PAGES[source]} by hand"
    )


def run(seen_path) -> list[str]:
    """The sources with a newer edition, among the pages that loaded. Prints one warning line to
    stderr per page that couldn't be fetched; the workflow turns those into annotations."""
    pages, unreachable = fetch_pages()
    for source, reason in unreachable.items():
        print(warning(source, reason), file=sys.stderr)
    return check(pages, json.loads(seen_path.read_text()))
