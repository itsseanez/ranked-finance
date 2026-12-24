# peer-data

Offline Python pipeline that turns public U.S. survey microdata (SCF, SIPP, CPS) into the small benchmark table behind "How you compare". It is not part of the app at runtime.

Raw survey files are never committed (`raw/` is git-ignored). IPUMS is never used.

## Commands

Run from this folder (needs [uv](https://docs.astral.sh/uv/)):

- `uv sync`: install Python 3.13 and the dependencies
- `uv run pytest`: run the tests
- `uv run ruff format`: format
- `uv run ruff check`: lint
- `uv run python -m peerdata download`: fetch the survey files and CPI-U into `raw/` (about 230 MB of zips; see METHODS.md "Downloads")
- `uv run python -m peerdata editions`: fetch each source's data page and print the sources that list a newer edition than `editions.json` (`{"SCF": 2025, "SIPP": 2025, "CPS": 2026}`, the newest year built; nothing printed when quiet; a fetch failure or a page with no edition year exits non-zero). The monthly `peer-data-editions` workflow runs it and opens one "New {source} edition available" issue per source. For a new edition: update the URLs in `download.py`, the `SURVEY_YEAR` constants and `editions.json`, then re-run `download` and `build` (see METHODS.md). Updating `editions.json` is a human step in that PR.
- `uv run python -m peerdata build`: write `backend/src/main/resources/db/migration/R__peer_benchmarks.sql` and `output/summary.md` from `raw/`
- `uv run python -m peerdata build --fixtures`: the same from the test fixtures, with lowered group minimums (fixture data, not real numbers)
