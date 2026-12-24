# 0032. Peer data from an offline Python pipeline, shipped as a repeatable migration

- **Status:** Accepted
- **Date:** 2026-12-23

## Context
"How you compare" (milestone 5C) shows how a household's rank, net worth, and after-tax income compare with similar U.S. households. The numbers come from three public surveys: the Fed's Survey of Consumer Finances (per-rank shares), the Census Bureau's SIPP (net worth percentiles), and the CPS ASEC (after-tax income percentiles). Turning their microdata into a small table means reading files of up to a few gigabytes, applying survey weights and implicates, and checking every approximation against the codebooks. A new edition arrives about twice a year. Three questions needed answers:

- **Which language for the pipeline.** TypeScript on Node is the maintainer's strongest language and already in the repo, but weighted quantiles and survey files would be written by hand. Java as a separate Maven module keeps one backend language but is the most code for CSV and statistics work and the hardest to review. Python with pandas is the standard tool for survey microdata and can fall back to the Stata or SAS files when a CSV is missing (the SCF's full public dataset already has none); its cost is a third language and toolchain for a script run about twice a year.
- **Where the files come from.** IPUMS offers cleaned, harmonized extracts, but its terms forbid redistributing them, and derived tables committed to an AGPL repository are a redistribution risk. The Fed's SCF files are public domain, and the Census Bureau asks only to be cited.
- **How the output reaches the app.** A JSON file loaded at startup needs a loader, a schema check, and its own idea of "changed". A generated repeatable Flyway migration (`R__*.sql`) is rerun by Flyway whenever its text changes, so a new edition is an ordinary reviewed diff that ships with the next release.

## Decision
The peer data is built offline by a Python pipeline in `tools/peer-data/` (uv, pandas, pytest, ruff) that reads the Census and Fed files directly, never IPUMS, and writes a generated repeatable migration, `R__peer_benchmarks.sql`, that empties and refills the install-level tables `peer_benchmarks` and `peer_rank_basis` and upserts `peer_editions` (V44). Only derived tables are committed; raw survey files and record-level extracts stay in the git-ignored `raw/`.

## Consequences
- The app has no pipeline code at runtime: it reads three small tables (a few thousand rows) that the app role may only `select`. Self-hosting needs nothing new.
- A new edition is a human step (`uv run python -m peerdata download`, then `build`), reviewed as the migration's diff plus `tools/peer-data/output/summary.md`. CI runs the pipeline's tests against small fixture CSVs only when `tools/peer-data/` changes; it never downloads the surveys.
- `peer_editions.loaded_at` moves only when a source's survey year changes, so rerunning the same edition (for a method fix) doesn't show the "comparison data updated" notice.
- The tables have no foreign keys to `rank_definitions`, because that table is filled from `ranks.json` at startup, after Flyway; on an empty database the repeatable migration would have nothing to point at. Check constraints list the rank keys instead, and `PeerRankBasisTest` fails when the thresholds the shares were computed with (`peer_rank_basis`) differ from `rank_definitions`, so changing a rank threshold forces a pipeline rerun.
- The test sweep (`TestDatabase`) leaves the peer tables alone, since the app role can't truncate them; tests read the fixture-built rows or insert their own as the schema owner.
- Python is a third language to maintain. It is confined to `tools/peer-data/`, with its own lockfile, formatter, and CI job.
- Census data is cited wherever the numbers appear (the sources line and `METHODS.md`).
