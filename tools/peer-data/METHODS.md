# Method notes

How the pipeline turns public survey files into the benchmark rows behind "How you compare". The design is in `docs/superpowers/specs/2026-12-22-how-you-compare-design.md`; this file records the exact variables and every approximation.

## SCF: per-rank shares

**Source:** Board of Governors of the Federal Reserve System, 2025 Survey of Consumer Finances. SCF public data is in the public domain.

**Docs mapped from (Dec 23, 2026):** the 2025 codebook (`federalreserve.gov/econres/files/codebk2025.txt`) and the current summary-extract SAS macro (`federalreserve.gov/econres/files/bulletin.macro.txt`, which already handles `YEAR=2025`). Both are the 2025 edition, so no variable was mapped from an older wave.

### Files and ids

- **Summary extract** (`SCFP2025`): one row per household per implicate, with the macro's derived variables (`LIQ`, `CCBAL`, `TPAY`, …).
- **Full public dataset** (`P25I6`): the raw `X` questions. Needed only for interest rates and loan purposes, which the extract leaves out.
- The two are joined on `Y1` (household id × 10 + implicate 1–5). `YY1` is the household id. The implicate is `Y1 mod 10`.
- **Header case:** the loader upper-cases every column name, so it reads either convention. The fixture uses upper case, as the Fed's summary-extract CSV does. **Task 7 re-checks** both real files' headers, and that `Y1` in the full file matches the extract's.
- `scf.load(summary_path, full_path=None)` reads the needed `X` columns from `full_path`, or from the same file when it is omitted (the test fixture is one pre-joined file).

### Columns `scf.load` produces

| Column | Source |
| --- | --- |
| `household` | `YY1` |
| `implicate` | `Y1 mod 10` |
| `weight` | `WGT` (already divided by 5 in the extract) |
| `age` | `AGE` (`X14`, the reference person's age) |
| `household_type` | `couple` when `MARRIED = 1` (married or living with a partner, `X8023` in 1, 2); otherwise `single_male` when `HHSEX = 1`, `single_female` when `HHSEX = 2` (`X8021`). In a couple the reference person is the man (the older partner in a same-sex couple), so sex only splits singles. |
| `liq` | `LIQ` = checking + saving + money market + call accounts + prepaid cards |
| `card_balance` | `CCBAL`: card balances after the last payment (`X413`, `X421`, `X424`, `X427`, `X430`), so a card paid in full is 0 |
| `card_rate` | `X7132` (percent × 100) ÷ 100. `-1` (no interest) is 0%. `0` (no card) is missing. |
| `loans` | a list of `Loan(balance, rate, kind)` per household, below |
| `gold_spending` | annual: `TOTSPENDNH` + 12 × `RENT` + 12 × (`TPAY` − 0.025 × `CCBAL`) |
| `fi_spending` | annual: `TOTSPENDNH` + 12 × `RENT` + 12 × `MORTPAY` |
| `investable` | `LIQ` + `CDS` + `NMMF` + `STOCKS` + `BOND` + `SAVBND` + `OTHMA` + `RETQLIQ` + (`ORESRE` − `RESDBT`) + `NNRESRE`, undiscounted |
| `retirement` | `RETQLIQ` (already inside `investable`; kept apart for the pre-tax discount) |

`TOTSPENDNH` is the annualized answer to `X7790` (spending excluding rent, mortgage and loan payments, investments, and retirement contributions). `RENT` and every `PAY*` variable are monthly.

### Payments (`TPAY`)

The macro builds `TPAY` (monthly) from: `CCPAY` (card, assumed 2.5% of `CCBAL` a month), `BNPLPAY` (33% of `BNPL`), mortgages and land contracts on the home (`PAYMORT1–3`, `PAYLC1–2`, `PAYLCO`), other home-purchase and home-improvement loans (`PAYMORTO`, `PAYHI1–2`), lines of credit (`PAYLOC1–3`, `PAYLOCO`), other residential property (`PAYORE1–2`, `PAYOREV`), vehicles (`PAYVEH1–4`, `PAYVEHM`, `PAYVEO1–2`, `PAYVEOM`), education (`PAYEDU1–7`), other installment loans (`PAYILN1–7`), margin, insurance and pension loans (`PAYMARG`, `PAYINS`, `PAYPEN*`).

- **Mortgage:** `MORTPAY` = `PAYMORT1–3` + `PAYORE1–2` + `PAYLC1–2` + `PAYLCO` + `PAYOREV` + home-equity line payments (`PAYLOC*` where the line is secured by the home).
- **Card:** `CCPAY` = 0.025 × `CCBAL`. The extract doesn't carry `CCPAY`, so it is recomputed from `CCBAL` with the macro's own formula.
- **Other:** everything else (`CONSPAY` plus `REVPAY` − `CCPAY`: other lines of credit, BNPL, installment, vehicle, education, margin, insurance and pension loans).
- **Gold** subtracts only the card part: the app treats card payments as transfers (card purchases are already spending), but every other debt payment is part of Gold's months.
- **Independence spending** (Diamond to Legend) keeps only the mortgage part, as Legend's number does. `MORTPAY` includes mortgages on other residential property (rentals, vacation homes) as well as the home; the app's mortgage debt type covers both too.

### Investable assets (Diamond to Legend)

Mirrors what the app counts (`LegendAssets`): cash, investment, and retirement accounts, plus equity in property other than the primary residence; never the home, vehicles, businesses, or belongings.

- **Kept from `FIN`:** `LIQ`, `CDS`, `NMMF` (mutual funds), `STOCKS`, `BOND`, `SAVBND`, `RETQLIQ`, `OTHMA` (annuities and trusts, the closest SCF item to managed investment accounts).
- `RETQLIQ` = `IRAKH` (IRAs, Keoghs) + `THRIFT` (account-type plans at current jobs) + `FUTPEN` (money left in account-type plans from past jobs) + `CURRPEN` (account-type plans now paying out). All four are account balances, so they count. Defined-benefit pension values aren't in `FIN` at all, so there's nothing to exclude.
- **Excluded from `FIN`:** `CASHLI` (cash value of life insurance) and `OTHFIN` (loans owed to the household, future proceeds, royalties, non-public stock, deferred compensation, and similar). Neither is an account the app would count.
- **Property added:** `ORESRE` − `RESDBT` (other 1–4 family homes, time shares, vacation homes, minus their debt; may be negative, as in the app) + `NNRESRE` (non-residential real estate, already net of its loans). `HOUSES`, `VEHIC`, `BUS`, and `OTHNFIN` are never counted.
- **Pre-tax discount:** the app cuts pre-tax retirement balances by `preTaxDiscount` (0.15) for Diamond, Master, Grandmaster, and Legend alike (`LegendAssets.counts`, `RankRules.preTaxDiscount`), and treats a retirement account with no tax setting as pre-tax. So the pipeline counts all of `RETQLIQ` at 1 − 0.15 for all four ranks. The SCF doesn't split Roth from traditional in the extract; treating every retirement account as pre-tax matches the app's default and slightly understates households with Roth balances.

### Loans (Silver and Platinum)

Each loan slot with a balance becomes `Loan(balance, rate, kind)`; `rate` is percent (the codebook's percent × 100 ÷ 100, `-1` meaning 0%), or missing where the survey asks no rate. `kind` is `mortgage`, `student`, or `other`, mirroring the app's debt types (the app maps "home equity" to mortgage).

| Slots | Balance | Rate | Kind |
| --- | --- | --- | --- |
| Home mortgages and land contracts 1–3 | `X805`, `X905`, `X1005` | `X816`, `X916`, `X1016` | mortgage |
| Lines of credit 1–3 | `X1108`, `X1119`, `X1130` | `X1111`, `X1122`, `X1133` | mortgage when secured by the home (`X1103`, `X1114`, `X1125` = 1), else other |
| Remaining lines of credit | `X1136` | none | other |
| Other home-purchase loan | `X1044` | `X1045` | other (the macro counts it as installment debt) |
| Home-improvement loan | `X1215` | `X1216` | other |
| Remaining home-improvement loans | `X1219` | none | other |
| Vehicle loans 1–4 | `X2218`, `X2318`, `X2418`, `X7169` | `X2219`, `X2319`, `X2419`, `X7170` | other |
| Remaining vehicle loans | `X2424` | none | other |
| Other-vehicle loans 1–2 | `X2519`, `X2619` | `X2520`, `X2620` | other |
| Remaining other-vehicle loans | `X2625` | none | other |
| Student loans 1–6 | `X7824`, `X7847`, `X7870`, `X7924`, `X7947`, `X7970` | none | student |
| Remaining student loans | `X7179` | none | student |
| Other installment loans 1–6 | `X2723`, `X2740`, `X2823`, `X2840`, `X2923`, `X2940` | `X2724`, `X2741`, `X2824`, `X2841`, `X2924`, `X2941` | by purpose (`X2710`, `X2727`, `X2810`, `X2827`, `X2910`, `X2927`): 83 (education) → student, 67 (vacation property) or 78 (investment real estate) → mortgage, else other |
| Remaining installment loans | `X7183` | none | other |

Mortgages on other residential property (`MORT1–3` inside `RESDBT`) are left out of the list: no rank test reads a mortgage's rate except Silver's, and their rates aren't asked in the same slots. Their balances still reduce `ORESRE` in investable assets.

Not in the list: BNPL balances (`BNPL`, no rate, usually interest-free and rarely an account the app sees), and `ODEBT` (loans against pensions and life insurance, margin loans): the app doesn't see these as debt accounts either (a margin loan nets inside a brokerage balance).

### Rank tests

Thresholds come from `backend/src/main/resources/ranks/ranks.json` (`peerdata.rules`), never constants. Today: Bronze 1,000.00; Silver 8.000%; Gold 3 months; Platinum 5.000%; Diamond / Master / Grandmaster / Legend 1 / 3 / 10 / 25 years; pre-tax discount 0.15. `averageMonths` and `minMonths` (how the app measures spending) and `growth` (a plan projection) are not SCF tests and are not read.

Targets are rounded to the cent before comparing, as the app's `RankEvaluator` does.

| Rank | Test |
| --- | --- |
| Bronze | `liq` ≥ `emergencyFund`. **Approximation:** `LIQ` is every checking, savings, money market, call, and prepaid account, broader than the account the app's user marks as the emergency fund. |
| Silver | Fails when `card_balance` > 0 and `card_rate` is over `maxApr` or missing; or when any loan with a balance has a rate over `maxApr`; or when a non-student loan with a balance has no rate. **Approximations:** the SCF records one card rate only (`X7132`, the card with the largest balance) and it is applied to every card balance. Student loans have no rate in the survey, so a student loan with no rate counts as not high-interest. Mortgages count, as in the app (the app's Silver reads every debt). An unknown rate on any other loan fails, mirroring the app, where a debt with no APR keeps Silver from being met. |
| Gold | `liq` ≥ `spendingMonths` × `gold_spending` ÷ 12. |
| Platinum | Fails on any carried card balance; on any non-mortgage loan (student loans included) whose rate is missing or at or over `coverBelowApr`; and when `liq` − Gold's target is less than the total of the remaining non-mortgage loans (the covered-loan rule). Mortgages never count. **Approximation:** a student loan has no rate in the survey, so it can never be shown to be under 5% and always fails Platinum, as a debt with no APR does in the app. |
| Diamond / Master / Grandmaster / Legend | `investable` − `preTaxDiscount` × `retirement` ≥ `spendingMultiple` × `fi_spending`. With a target of 0, the household also needs something to count (as the app needs a counted account). |

Ranks stack: a household's flag for a rank is true only when every lower rank's test passes too. Iron (everyone) is never emitted.

### Groups, implicates, and sample sizes

- Groups come from `groups.expand` on `age` and `household_type`: each age band × couple / single man / single woman, plus the singles and whole-band fallbacks, plus all households.
- **Implicates:** each share is computed on each implicate with `WGT`, then averaged across the 5 implicates (`stats.across_implicates`). Implicates are never treated as separate households.
- **Sample size** is the number of distinct households (`YY1`) in the group. A group under 100 households (`groups.MIN_SHARE_SAMPLE`) produces no rows.
- `share` is a float rounded to 5 decimals (the table's column is `numeric(6,5)`).

## Percentile rows (SIPP and CPS)

Both surveys produce `PercentileRow`s (`peerdata/rows.py`): `source`, `survey_year`, `unit` (`household` or `person`), `age_band`, `household_type`, `metric`, `percentile` (1–99), `value`, `sample_size`.

- **Cut points:** `stats.weighted_percentiles` (the p-th cut point is the smallest value whose cumulative weight share reaches p/100). Weights only need to be proportional, so CPS's implied-decimal weights are used as read.
- **Inflation:** each cut point is multiplied by `cpi_factor`, which the caller computes with `cpi.factor` (SIPP: net worth is a stock as of Dec 31, 2024, so from December 2024; CPS: income is calendar 2025, so from the 2025 monthly average; both to the latest published month). BLS published no CPI-U for October 2025 (the federal shutdown), so the CPS average uses the 11 months it has; `build` says so in `output/summary.md`. The product is a `Decimal` rounded to cents with `ROUND_HALF_EVEN`. Negative values (net worth below zero) are kept.
- **Groups:** `groups.expand` on the reference person's age and the household type, so each age band × couple / single man / single woman, the singles and whole-band fallbacks, and all households.
- **Sample sizes:** a group with fewer than 200 unweighted records (`groups.MIN_PERCENTILE_SAMPLE`) produces no rows. `sample_size` counts households (household rows) or persons (person rows) with a usable value and a positive weight.
- **Living with parents (person rows):** unpartnered adults (18 and over, no spouse or unmarried partner in the household) who are not the householder and have at least one parent in the household, by the survey's parent pointers. A householder whose parent lives with them is in their own home, not their parents', so they are left out. Each age band × single man / single woman, with `single` and `all` fallbacks (both are every such person in the band), plus all ages. The person's own age and sex place them; the couple groups are always empty and are never emitted.
- **Survey year:** a module constant (`sipp.SURVEY_YEAR = 2025`, `cps.SURVEY_YEAR = 2026`), overridable by the `survey_year` argument. Update it with each new edition.

## SIPP: net worth percentiles

**Source:** U.S. Census Bureau, 2025 Survey of Income and Program Participation (SIPP), public-use file. Cite the Census Bureau. Read from Census directly (`www2.census.gov/programs-surveys/sipp/data/datasets/2025/pu2025_csv.zip`), never IPUMS.

**Docs mapped from (Dec 23, 2026):** the 2025 SIPP Users' Guide (`www2.census.gov/programs-surveys/sipp/tech-documentation/methodology/2025_SIPP_Users_Guide.pdf`), the 2025 data dictionary (`…/tech-documentation/data-dictionaries/2025/2025_SIPP_Data_Dictionary.pdf`), the 2025 schema (`pu2025_schema.json`) and Census's `2025_sipp_python_input_example.py`. The real file's header row was read (only the header) to confirm the names. All 2025 edition.

### File

- `pu2025.csv` inside `pu2025_csv.zip` (about 3 GB unzipped, 5,203 columns). **Pipe-delimited (`|`)** with a header row, despite the `.csv` name. Person-month records: up to 12 per person (`MONTHCODE` 1–12 = January–December 2024).
- **Read only the needed columns** (`usecols`), as Census's own example does; the whole file doesn't fit in memory. Ids (`SSUID`, `SHHADID`, `ERESIDENCEID`) are read as text so leading zeros survive.
- `sipp.percentile_rows(path, cpi_factor)` takes the path of `pu2025.csv`.

### Variables

| Use | Variable | Notes |
| --- | --- | --- |
| Person | `SSUID` + `PNUM` | Users' Guide 3.4 |
| Household (that month) | `SSUID` + `ERESIDENCEID` | Users' Guide 3.5.3: the monthly residence id with the sample unit identifies the household a person lived in that month. When one residence has more than one householder (rare), the Guide says to split by `SHHADID`; the household key is `SSUID` + `ERESIDENCEID` + `SHHADID` for householders. |
| Month | `MONTHCODE = 12` | December 2024 only: wealth is "as of the last day of the reference period", and `THNETWORTH`'s universe is defined on month 12. 12 monthly records become one. |
| In universe | `RIN_UNIV = 1` | |
| Householder | `ERELRPE` in (1, 2) | 1 = householder with relatives, 2 = householder with no relatives (Users' Guide 3.5.2). |
| Age | `TAGE_EHC` (December) | Monthly age, so the age at the date the wealth is measured. |
| Sex | `ESEX` | 1 = male, 2 = female |
| Spouse present | `EPNSPOUS_EHC` (December) | person number of the spouse that month (universe: married, spouse present) |
| Partner present | `EPNCOHAB_EHC` (December) | person number of the unmarried partner that month |
| Parents present | `RPNPAR1_EHC`, `RPNPAR2_EHC` (December) | person numbers of parents that month |
| Household net worth | `THNETWORTH` | household-level, copied to every member; universe: households with a member 15+ in month 12 |
| Person net worth | `TNETWORTH` | `TVAL_AST` − `TDEBT_AST`; universe: 15+ in month 12 |
| Weight | `WPFINWGT` (December) | final person weight |

- **Couple:** the householder's December spouse or unmarried-partner pointer names a person who has a December record in the same household (`SSUID` + `ERESIDENCEID`). Otherwise single man / single woman by the householder's `ESEX`. Married and cohabiting are treated alike, as the spec asks.
- **Living with parents:** a December person 18+, not the householder (`ERELRPE` not 1 or 2), whose spouse and partner pointers name nobody in their household, and whose `RPNPAR1_EHC` or `RPNPAR2_EHC` names a person in their household. Value `TNETWORTH`, weight their December `WPFINWGT`.
- The interview-month pointers (`EPNSPOUSE`, `EPNCOHAB`, `EPNPAR1/2`) are not used: the interview happened in 2025, after the wealth date, so the monthly `_EHC` pointers for December describe the household the wealth belongs to.

### Weighting (confirmed)

SIPP has no household weight. The 2025 Users' Guide, section 7.3.3 (Reference Month Weights), says: "Household, family, or subfamily weights can be derived from the final person weights. One option is to use the average of the person month weights for all persons in the household, family, or subfamily. Another option is to specify a household, family, or subfamily reference person and use his or her person month weight as the household, family, or subfamily weight." Table 7-1 gives `WPFINWGT` in December of the reference year for calendar-year estimates. The pipeline takes the second documented option: the householder's December `WPFINWGT`.

### Approximations and gaps

- `ERELRPE` is the relationship to the householder **at the interview** (2025). A December 2024 household whose interview-time householder wasn't living there in December (movers) has no `ERELRPE` 1 or 2 record and is dropped. **Task 7 counts** December households (`SSUID` + `ERESIDENCEID`) with no householder, and reports the share.
- `THNETWORTH` is assumed to belong to the December household. **Task 7 checks** that it equals the sum of December members' `TNETWORTH` for most households.
- Net worth includes home equity, vehicles, and businesses, as the SIPP defines it. This is the survey's definition, not the app's investable assets.

## CPS ASEC: after-tax income percentiles

**Source:** U.S. Census Bureau, Current Population Survey, 2026 Annual Social and Economic Supplement (CPS ASEC), public-use file. Income is for calendar 2025. Cite the Census Bureau. Read from Census directly (`www2.census.gov/programs-surveys/cps/datasets/2026/march/asecpub26csv.zip`), never IPUMS.

**Docs mapped from (Dec 23, 2026):** the 2026 ASEC public-use data dictionary (`…/cps/datasets/2026/march/asec2026_ddl_pub_full.pdf`) and the record layouts `hhldfmt.txt` and `persfmt.txt` in the same folder. The real files' header rows were read (only the headers) to confirm the names. All 2026 edition.

### Files

- `asecpub26csv.zip` holds `hhpub26.csv` (households), `ffpub26.csv` (families, not used), `pppub26.csv` (persons) and `asec_csv_repwgt_2026.csv` (replicate weights, not used). Comma-separated, upper-case headers.
- `cps.percentile_rows(path, cpi_factor)` takes the **folder** holding the unzipped files and reads the one `hhpub*.csv` and one `pppub*.csv` in it (so a new edition's `hhpub27.csv` needs no code change). Only the needed columns are read.

### Variables

| Use | Variable | Notes |
| --- | --- | --- |
| Household id | `H_SEQ` (household file), `PH_SEQ` (person file) | persons join households on `PH_SEQ = H_SEQ` |
| Interviewed household | `H_HHTYPE = 1` | `HSUP_WGT`'s universe |
| Household weight | `HSUP_WGT` | 2 implied decimals (`114886` = 1,148.86); proportional, so used as read |
| Person line | `A_LINENO` | |
| Householder | `A_EXPRRP` in (1, 2) | 1 = reference person with relatives, 2 = without relatives |
| Age | `A_AGE` | top-coded (80 = 80–84, 85 = 85+); both are in 75+ |
| Sex | `A_SEX` | 1 = male, 2 = female |
| Spouse present | `A_SPOUSE` > 0 | spouse's line number, 0 when none |
| Partner present | `PECOHAB` > 0 | cohabiting partner's line number, −1 when none |
| Parents present | `PEPAR1` > 0 or `PEPAR2` > 0 | parent line numbers, −1 when none |
| Income | `PTOTVAL` | total person income (universe 15+), before taxes; may be negative |
| Payroll tax | `FICA` | "Social security retirement payroll deduction", every person |
| Federal income tax | `FEDTAX_AC` | after refundable credits (`FEDTAX_BC` − `ACTC_CRD` − `EIT_CRED`), so it can be negative; universe: tax unit head or dependent filer |
| State income tax | `STATETAX_A` | after credits; universe: tax unit head or dependent filer |
| Dependent | `DEP_STAT` > 0 | the line number of the filer claiming this person; 0 when not a dependent |
| Person weight | `MARSUPWT` | 2 implied decimals; proportional, used as read |

### After-tax income

- **Household** (`cps.after_tax_household`): Σ members' `PTOTVAL` − Σ members' `FICA` − Σ over the household's tax units of the unit's `FEDTAX_AC` + `STATETAX_A`. The dictionary puts each tax unit's taxes on the **tax unit head's record only** (universe "Tax unit head or dependent filer"); a spouse or a non-filing dependent carries 0. So summing the tax columns over all members counts each unit once, at its head, plus any dependent filer's own return, which is also tax the household pays. `TAX_ID` (the tax unit id) isn't needed for this and isn't read. **Task 7 checks** on the real file that no tax unit has a nonzero `FEDTAX_AC` or `STATETAX_A` on more than one non-dependent member (that would mean the values are copied, and the sum would double count).
- **Person** (`cps.after_tax_person`, living with parents): `PTOTVAL` − own `FICA` − own `FEDTAX_AC` and `STATETAX_A` only when the person heads their own tax unit (`DEP_STAT` = 0). A dependent in a parent's tax unit subtracts only their own `FICA`; their parent's tax unit pays the income tax. **Approximation:** a dependent who files their own return (a dependent filer) has a small tax of their own on their record, which person rows don't subtract.
- **Cross-check:** `HTOTVAL` (household total income) should equal Σ members' `PTOTVAL`. It isn't used; **Task 7 checks** the two agree.
- Rows: households with `H_HHTYPE = 1`, at least one person, and a householder. Couple = the householder has `A_SPOUSE` > 0 or `PECOHAB` > 0; otherwise single man / single woman by the householder's `A_SEX`.
- **Living with parents:** persons 18+ who are not the householder (`A_EXPRRP` not 1 or 2), with `A_SPOUSE` = 0, `PECOHAB` ≤ 0, and `PEPAR1` > 0 or `PEPAR2` > 0. Weight `MARSUPWT`.

### Gaps (named, not hidden)

- **State credits:** `STATETAX_A` is state tax after the credits Census's model applies. State credits outside the model (and local income taxes) aren't in the public file, so a household with them pays a little less than the figure assumes.
- **Modeled, not reported:** every tax figure is Census's tax model, not a return.
- **`FICA` coverage:** the variable is labeled "Social security retirement payroll deduction". **Task 7 checks** whether it includes the Medicare part (compare to 7.65% of wages under the wage base); if it is Social Security only, after-tax income is slightly overstated, and this line says so.
- **Payroll deductions:** CPS counts pay before 401(k) contributions and health premiums. The app's side (deposits into shared accounts) never sees them, so the app's number runs lower than the CPS definition for households that contribute. The income card says "Deposits after tax and payroll deductions like 401(k)."

## Output

`uv run python -m peerdata build` writes `backend/src/main/resources/db/migration/R__peer_benchmarks.sql` (a repeatable Flyway migration, ADR 0032) and `output/summary.md`. Rows are sorted (metric, source, unit, age band, type, then rank or percentile), so a new edition's diff shows only what moved. `peer_rank_basis` gets one row per rank in `ranks.json`: the params the SCF tests read (`rules.basis`), and `{}` for Iron; the backend's `PeerRankBasisTest` fails when any of them differs from `rank_definitions`. `peer_editions.loaded_at` changes only when a source's survey year changes. SCF rows have no `dollar_month` (shares are ratios); SIPP and CPS rows carry the CPI-U month they were adjusted to.

`build --fixtures` builds from `tests/fixtures/` (with a made-up CPI series, `cpi_small.csv`) and lowers the group minimums to 2 households (shares) and 4 records (percentiles), so the tiny fixtures produce rows. The committed migration says so in its header until the real run replaces it.

## Downloads

`uv run python -m peerdata download` fetches into `raw/`, one folder per source, and runs nothing it downloads:

- SCF 2025 summary extract, CSV: `https://www.federalreserve.gov/econres/files/scfp2025excel.zip` → `raw/scf_summary/`
- SCF 2025 full public dataset: `https://www.federalreserve.gov/econres/files/scf2025s.zip` → `raw/scf_full/`. The Fed publishes no CSV of it, so the Stata file is read with pandas and only `Y1` and the `X` columns the SCF step uses are written to `raw/scf_full/p25i6_x.csv`.
- SIPP 2025: `https://www2.census.gov/programs-surveys/sipp/data/datasets/2025/pu2025_csv.zip` → `raw/sipp/`
- CPS ASEC 2026: `https://www2.census.gov/programs-surveys/cps/datasets/2026/march/asecpub26csv.zip` → `raw/cps/`
- CPI-U (`CUUR0000SA0`, not seasonally adjusted) from the BLS public API, `https://api.bls.gov/publicAPI/v2/timeseries/data/`, from 2024 → `raw/cpi/cpi_u.csv` (`month,value`; annual averages and unpublished months left out). No key is needed; set `PEERDATA_BLS_KEY` to use a BLS registration key.

Requests send a plain `User-Agent` (`peer-data-pipeline/0.1`) and no personal contact.
