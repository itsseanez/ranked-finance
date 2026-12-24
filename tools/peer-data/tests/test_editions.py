from pathlib import Path

import pytest

from peerdata import editions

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
