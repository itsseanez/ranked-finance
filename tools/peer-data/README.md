# peer-data

Offline Python pipeline that turns public U.S. survey microdata (SCF, SIPP, CPS, and the BLS Consumer Expenditure Survey) into the small benchmark table behind "How you compare". It is not part of the app at runtime.

Raw survey files are never committed (`raw/` is git-ignored). IPUMS is never used.

## Commands

Run from this folder (needs [uv](https://docs.astral.sh/uv/)):

- `uv sync`: install Python 3.13 and the dependencies
- `uv run pytest`: run the tests
- `uv run ruff format`: format
- `uv run ruff check`: lint
- `uv run python -m peerdata download`: fetch the survey files and CPI-U into `raw/` (about 230 MB of zips, plus the CE Interview zip; see METHODS.md "Downloads" and "CE download" below)
- `uv run python -m peerdata editions`: fetch each source's data page and print the sources that list a newer edition than `editions.json` (`{"SCF": 2025, "SIPP": 2025, "CPS": 2026, "CE": 2025}`, the newest year built; nothing printed when quiet). A page that can't be fetched (bls.gov often refuses scripted requests with HTTP 403) prints a `warning: could not reach the {source} editions page ...` line to stderr and the other sources are still checked; the command still exits 0. A page that loads but shows no edition year exits non-zero (its pattern needs updating). The monthly `peer-data-editions` workflow runs it, opens one "New {source} edition available" issue per source, and turns each warning into a GitHub warning annotation, so check that source's page by hand. For a new edition: update the URLs in `download.py`, the `SURVEY_YEAR` constants and `editions.json`, then re-run `download` and `build` (see METHODS.md). Updating `editions.json` is a human step in that PR.
- `uv run python -m peerdata build`: write `backend/src/main/resources/db/migration/R__peer_benchmarks.sql` and `output/summary.md` from `raw/`
- `uv run python -m peerdata build --fixtures`: the same from the test fixtures, with lowered group minimums (fixture data, not real numbers)

## CE download

`download` fetches the BLS Consumer Expenditure Survey's 2025 Interview PUMD zip (`https://www.bls.gov/cex/pumd/data/csv/intrvw25.zip`, listed on `https://www.bls.gov/cex/pumd_data.htm`) last. bls.gov often refuses scripted requests (HTTP 403); then `download` stops with a message after every other source is in place. Download the zip in a browser instead and unzip it into `raw/ce/` (any subfolder is fine, so the zip's own `intrvw25/` folder can stay):

```sh
mkdir -p raw/ce && unzip ~/Downloads/intrvw25.zip -d raw/ce
```

`build` reads every `fmli*.csv`, `mtbi*.csv`, and `memi*.csv` under `raw/ce/` (names matched case-insensitively) and fails, naming the missing kind, if any is absent. The member files (`memi`) are required: they mark unmarried partners as couples. The monthly edition check reads the same BLS data page; when refused, it warns and checks the other sources. Cite the U.S. Bureau of Labor Statistics for every CE figure.
