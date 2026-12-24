# peer-data

Offline Python pipeline that turns public U.S. survey microdata (SCF, SIPP, CPS) into the small benchmark table behind "How you compare". It is not part of the app at runtime.

Raw survey files are never committed (`raw/` is git-ignored). IPUMS is never used.

## Commands

Run from this folder (needs [uv](https://docs.astral.sh/uv/)):

- `uv sync`: install Python 3.13 and the dependencies
- `uv run pytest`: run the tests
- `uv run ruff format`: format
- `uv run ruff check`: lint
