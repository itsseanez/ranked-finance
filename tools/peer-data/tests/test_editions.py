import urllib.error
from pathlib import Path

import pytest

from peerdata import __main__, editions

FIXTURES = Path(__file__).parent / "fixtures" / "editions"
SEEN = {"SCF": 2025, "SIPP": 2025, "CPS": 2026, "CE": 2025}


def pages(**override: str) -> dict[str, str]:
    found = {s: (FIXTURES / f"{s.lower()}.html").read_text() for s in SEEN}
    return {**found, **override}


def test_same_year_quiet():
    assert editions.check(pages(), SEEN) == []


def test_new_year_detected():
    page = '<a href="/econres/files/scf2028s.zip">x</a>' + pages()["SCF"]
    assert editions.check(pages(SCF=page), SEEN) == ["SCF"]


def test_each_source_pattern_finds_its_newest_year():
    assert {s: editions.latest_year(s, h) for s, h in pages().items()} == SEEN


def test_older_year_than_seen_is_not_new():
    assert editions.check(pages(), {**SEEN, "SIPP": 2030}) == []


def test_page_without_a_year_fails_loudly():
    with pytest.raises(ValueError, match="CPS"):
        editions.check(pages(CPS="<html>moved</html>"), SEEN)


def test_ce_edition_watched():
    html = (FIXTURES / "ce.html").read_text()
    assert editions.latest_year("CE", html) == 2025


def test_one_blocked_source_does_not_hide_others(monkeypatch, capsys):
    newer_scf = '<a href="/econres/files/scf2028s.zip">x</a>' + pages()["SCF"]
    by_url = {editions.PAGES[s]: html for s, html in pages(SCF=newer_scf).items()}

    def fetch(url: str) -> str:
        if url == editions.PAGES["CE"]:
            raise urllib.error.HTTPError(url, 403, "Forbidden", {}, None)
        return by_url[url]

    monkeypatch.setattr(editions, "_fetch_page", fetch)
    __main__.main(["editions"])  # returns normally: exit 0

    out, err = capsys.readouterr()
    assert out.split() == ["SCF"]
    assert "warning: could not reach the CE editions page (HTTP 403)" in err
    assert editions.PAGES["CE"] in err


def test_unreachable_sources_are_listed_not_raised(monkeypatch):
    def fetch(url: str) -> str:
        raise urllib.error.URLError("timed out")

    monkeypatch.setattr(editions, "_fetch_page", fetch)
    pages_found, unreachable = editions.fetch_pages()
    assert pages_found == {}
    assert set(unreachable) == set(editions.PAGES)
    assert "timed out" in unreachable["SCF"]
