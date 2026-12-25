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

**Approximation (kept, maintainer decision Dec 23, 2026):** `X7790` asks the household to *include* car and other large purchases, and `TPAY` includes vehicle-loan payments. So a car bought on a loan in the last 12 months can count twice in Gold's spending (the purchase and the payments), which makes Gold slightly harder to meet for those households. Independence spending (Diamond to Legend) keeps only mortgage payments, so it is not affected.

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
| Other installment loans 1–6 | `X2723`, `X2740`, `X2823`, `X2840`, `X2923`, `X2940` | `X2724`, `X2741`, `X2824`, `X2841`, `X2924`, `X2941` | by purpose (`X2710`, `X2727`, `X2810`, `X2827`, `X2910`, `X2927`), in the public file's collapsed codes: 1 (own home purchase or vacation property) → mortgage, else other. Code 9 mixes medical with education and code 7 mixes business with investment real estate, so neither can be split; every installment loan with a balance carries a rate, so the kind only matters to Platinum's mortgage exclusion |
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
| Platinum | Fails on any carried card balance; on any non-mortgage loan whose rate is at or over `coverBelowApr`; on any non-mortgage, non-student loan whose rate is missing; and when `liq` − Gold's target is less than the total of the remaining non-mortgage loans (the covered-loan rule). Mortgages never count. **Approximation:** the 2025 SCF asks no interest rate for education loans (the nearest item is `X7879` and its slots `X7884`, `X7889`, `X7894`, `X7899`, `X7994`: whether the loan is a federal student loan), so a student loan's rate is unknown and never known to be over 5%. A student loan with no rate counts as low-rate debt under the covered-loan rule: its balance joins the total that savings beyond Gold's target must cover. A student loan with a recorded rate follows the normal rule. Maintainer decision (Dec 24, 2026), replacing the Dec 23 call that student loans always fail Platinum. Effect on the under-35 Platinum share (2026 run): 12.9% as built (was 11.1% under the Dec 23 rule; 15.3% if student loans were ignored). **Approximation:** the public file groups investment real estate (purpose 78) with business loans in code 7, so an installment loan on an investment property counts as non-mortgage debt that savings must cover, not as a mortgage. Also kept by maintainer decision. |
| Diamond / Master / Grandmaster / Legend | `investable` − `preTaxDiscount` × `retirement` ≥ `spendingMultiple` × `fi_spending`. With a target of 0, the household also needs something to count (as the app needs a counted account). |

Ranks stack: a household's flag for a rank is true only when every lower rank's test passes too. Iron (everyone) is never emitted.

### Groups, implicates, and sample sizes

- Groups come from `groups.expand` on `age` and `household_type`: each age band × couple / single man / single woman, plus the singles and whole-band fallbacks, plus all households.
- **Implicates:** each share is computed on each implicate with `WGT`, then averaged across the 5 implicates (`stats.across_implicates`). Implicates are never treated as separate households.
- **Sample size** is the number of distinct households (`YY1`) in the group. A group under 100 households (`groups.MIN_SHARE_SAMPLE`) produces no rows.
- `share` is a float rounded to 5 decimals (the table's column is `numeric(6,5)`).

### Rank depth

Alongside each rank share, `scf.depth_rows` writes how far past a rank's line a group's savings reach: the share of the group that holds the rank (stacked, as above) with at least a given step saved. They are `rank_depth` rows with the step in `value` and the share in `share`.

- **Measures:** Gold counts months of Gold spending (`liq` ÷ (`gold_spending` ÷ 12)). Diamond, Master, Grandmaster, and Legend count years of FI spending (`investable` − `preTaxDiscount` × `retirement`, over `fi_spending`). A household with no spending has a measure of 0, not infinity. Both are rounded to 9 places, because the rank flags compare in cents but the measures divide floats, and a household exactly on a step could otherwise land at 2.9999999999999996 and miss it.
- **Approximation (Gold):** `LIQ` is every checking, savings, money market, call, and prepaid account, broader than the accounts the app's user marks as the emergency fund, which are all the app's Gold counts. So other households' months run high next to the app's, and holding Gold with a given number of months looks more common than it would be measured the app's way.
- **Steps and caps:** whole steps from the rank's own rule up to a cap. Gold runs from `spendingMonths` (3) to 36 months. Each year rank runs from its multiple (1, 3, 10, 25) to 100 years. A household past a cap still counts at every step up to it.
- **Shares** are computed per implicate with `WGT` and averaged across the five, like rank shares. A household that doesn't hold the rank counts at no step.
- **Households** is the count of distinct households that hold the rank and reach the step in all five implicates. A household missing from any implicate never counts. `rank_share` rows carry the same kind of count: households holding the rank in all five.
- **A group whose weights all sum to zero** raises, as it does for rank shares.
- **The floor of 5:** the table stores `households` so the server can leave out any figure built on fewer than 5 households (disclosure) and fall back to a wider group when a group is too thin. The pipeline writes every row for a group over the sample minimum and doesn't apply the floor itself.

### Savings depth

A household can qualify for a lower rank than its savings suggest: six years of expenses saved, but an emergency fund short of Gold, qualifies for Silver. `scf.savings_rows` writes `savings_depth` rows for it: among a group's households **at a rank or lower**, the share with at least a given step saved ("1 in N who hold Silver or lower have saved 6 years").

- **At a rank or lower** means not meeting the next rank up (stacked). Households above the rank are left out of both sides of the share, so it isn't a share of the whole group.
- **`item` is the unit.** `months` is Gold's measure (cash over Gold spending), for Iron to Gold. `years` is the one Diamond to Legend use, for Iron to Grandmaster. Steps start at 1 and stop at rank depth's caps.
- **Counts:** `sample_size` is the households at the rank or lower, and the 100-household minimum applies to them. `households`, with the floor of 5, is those at the step in all five implicates while at the rank or lower in all five.

## SCF: debts, assets, and ratios

**Source and docs:** the same 2025 summary extract (`SCFP2025`) and SAS macro (`bulletin.macro.txt`) as the rank shares; variables confirmed in both on Dec 24, 2026. Every variable below is in the real 2025 extract's header, so none was substituted. `scf.item_rows(df, *, cpi_factor, min_share, min_percentile)` turns `scf.load`'s output into `rows.ItemRow`s with `source` `SCF` and `unit` `household`.

### Columns `scf.load` adds

| Column | Source (summary extract) |
| --- | --- |
| `debt_card` | `CCBAL`: the balance left after the last payment, so a card paid in full is 0 (the carried balance, as ranks count it) |
| `debt_auto` | `VEH_INST`: vehicle loans 1–4 and remaining, other-vehicle loans 1–2 and remaining |
| `debt_student` | `EDN_INST`: education loans 1–6 and remaining (the installment-loan purpose 83 the macro also adds never occurs in the public file's collapsed codes) |
| `debt_mortgage` | `MRTHEL`: first, second, and third mortgages on the primary residence **plus home equity lines secured by it** (`X1108`, `X1119`, `X1130` where `X1103`, `X1114`, `X1125` = 1) and a pro-rated share of the remaining lines (`X1136`). The macro already folds HELOCs in (`MRTHEL` = `NH_MORT` + `HELOC`), matching the app, which files a home equity line under its mortgage type, so nothing is added here. |
| `debt_other` | `RESDBT` + `OTHLOC` + `OTH_INST` + `ODEBT`: mortgages and loans on other residential property (rentals, vacation homes), lines of credit not secured by the home, other installment loans (`INSTALL` − `VEH_INST` − `EDN_INST`: other home-purchase and home-improvement loans, the purpose-coded installment loans, remaining installment loans, and BNPL), and loans against pensions and life insurance plus margin loans |
| `debt_total` | `DEBT` = `MRTHEL` + `RESDBT` + `OTHLOC` + `CCBAL` + `INSTALL` + `ODEBT`, so the five types sum to it exactly (checked on the 2026 run: every row) |
| `debt_to_income` | `DEBT2INC` = `DEBT` ÷ `INCOME` (gross household income); 10 when there is debt and no income, 0 with no debt |
| `payment_to_income` | `PIRTOTAL` = `TPAY` ÷ the larger of `INCOME` ÷ 12 and a small floor (the macro's `100/&CPIADJ89`) |
| `payment_over_40` | `PIR40` = 1 (`PIRTOTAL` > 0.4) |
| `saved` | `SAVED` = 1. The macro: `WSAVED` is 1 spending exceeded income, 2 equaled it, 3 was less, over the past year (`X7508`, `X7509`, `X7510`); `SAVED` = 1 only for 3 ("spent less than income, 0 = all others"). So spending equal to income counts as not saved, as in the app ("You spent less than you brought in") |
| `asset_cash` | `LIQ` + `CDS` (checking, savings, money market, call, prepaid, plus certificates of deposit) |
| `asset_retirement` | `RETQLIQ` (IRAs, Keoghs, account-type plans at current and past jobs and those paying out; see Investable assets) |
| `asset_investments` | `STOCKS` + `NMMF` + `BOND` + `SAVBND` (directly held stocks, mutual funds, bonds, savings bonds; outside retirement accounts) |
| `owner` | `HOUSECL` = 1 (owns the ranch, farm, mobile home, house, condo, or co-op lived in; 2 otherwise) |
| `home_equity` | `HOUSES` − `MRTHEL` (the macro's `HOMEEQ`: the home's value minus every loan secured by it, home equity lines included). May be negative (underwater). |

`OTHMA` (annuities, trusts) is in Diamond to Legend's investable assets but in no asset row here: the app's investment row is taxable brokerage. `CASHLI`, `OTHFIN`, vehicles, businesses, and other property are in no row.

### Rows `item_rows` produces

| `metric` | `item` | Kind | Over |
| --- | --- | --- | --- |
| `debt_holder_share` | `card`, `auto`, `student`, `mortgage`, `other` | share with a balance > 0 | all households |
| `debt_holder_median` | same | weighted median (p50) balance | holders of that type |
| `debt_total` | none | p1–p99 | all households, zeros included |
| `debt_to_income` | none | p1–p99, **percent** (0.35 → 35.00) | all households |
| `payment_to_income` | none | p1–p99, percent | all households |
| `payment_over_40_share` | none | share | all households |
| `saved_share` | none | share | all households |
| `asset` | `cash`, `retirement`, `investments` | p1–p99 | all households, zeros included |
| `asset` | `home_equity` | p1–p99 | **owners** (`HOUSECL` = 1) only |
| `home_ownership` | none | share | all households |

- **Implicates and weights as for rank shares:** each statistic is computed on each implicate with `WGT` and averaged across the five (cut points element-wise, `stats.across_implicates`). A holder median is averaged over the implicates that have any holder of that type (with 100 holders every implicate has some; a missing implicate would otherwise have no median to average).
- **Cut points** use `stats.weighted_percentiles` (the smallest value whose cumulative weight reaches p/100), so a median between two holders is the lower one.
- **Sample sizes** are distinct households (`YY1`): shares need 100 in the group (`groups.MIN_SHARE_SAMPLE`); a holder median needs 100 distinct holders of that type (a household counts if it holds in any implicate); cut points need 200 (`groups.MIN_PERCENTILE_SAMPLE`), for home equity 200 owners. `sample_size` on each row is that count (holders for a median, owners for home equity). Only fixture builds lower the minimums.
- **Inflation:** dollar values (holder medians, `debt_total`, `asset`) go through `rows.adjust(value, cpi_factor)`. `build` computes the factor from the 2025 CPI-U average to the latest month (the SCF's dollars are as of the 2025 interviews), as for CPS income; ratios (percent) and shares are not adjusted. Shares are rounded to 5 decimals (`numeric(6,5)`), percents to 2 places.

### Approximations (named, not hidden)

- **BNPL is "other" debt.** `INSTALL` includes buy-now-pay-later balances, so `OTH_INST` and the Other row do. In 2025 that is a small balance for most who have one, but it raises the share holding other debt. The app sees BNPL only where a provider reports it.
- **Other debt includes other property's mortgages** (`RESDBT`), per the spec's Mortgage row (primary residence only). The app's mortgage debt type covers rental and vacation-home mortgages too, so a household with one compares it against the SCF's Other row only if the backend files it there; the backend task decides and records it.
- **Investment-property installment loans** (public purpose code 7, mixed with business) fall in `OTH_INST`, so they count as other debt, as in 5C's Platinum rule.
- **`DEBT2INC` caps at 10** (1,000%) for households with debt and no income; those sit at the top cut points.
- **`PIRTOTAL` uses `TPAY`**, which includes the macro's assumed card payment (2.5% of `CCBAL`) and BNPL's (33% of `BNPL`), not actual card payments.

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
| Payroll tax | `FICA` | "Social security retirement payroll deduction", every person; on the 2026 file it is 7.65% of wages, so it includes Medicare |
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
- **`FICA` coverage:** despite its label ("Social security retirement payroll deduction"), `FICA` is 7.65% of wages for wage earners under the wage base on the 2026 file (median and 5th–95th percentiles all 0.0765), so it includes the Medicare part.
- **Payroll deductions:** CPS counts pay before 401(k) contributions and health premiums. The app's side (deposits into shared accounts) never sees them, so the app's number runs lower than the CPS definition for households that contribute. The income card says "Deposits after tax and payroll deductions like 401(k)."

## CE: spending means

**Source:** U.S. Bureau of Labor Statistics, Consumer Expenditure Surveys, 2025 Interview Survey public-use microdata (PUMD). Cite the BLS. Read from BLS directly (`www.bls.gov/cex/pumd_data.htm`).

**Docs mapped from (Dec 24, 2026):** the PUMD data dictionary (`www.bls.gov/cex/pumd/ce-pumd-interview-diary-dictionary.xlsx`, Variables and Codes sheets), the hierarchical groupings (`www.bls.gov/cex/pumd/stubs.zip`: `CE-HG-Inter-2024.txt` and `CE-HG-Integ-2025.txt`), and the PUMD Getting Started Guide (`www.bls.gov/cex/pumd-getting-started-guide.htm`, sections 6.1 and 6.3.1). BLS publishes no Interview-only grouping from 2025 on ("only the integrated groupings are available"), so the UCC lists come from the 2024 Interview grouping and the 2025 integrated one together. The real 2025 files were read in Task 6 (Dec 24, 2026): see "Confirmed in the 2026 run" below and "2026 run, 5C-2".

### Files

- The 2025 Interview CSV package. A calendar year needs "all four quarters of the year of interest and the first quarter for the subsequent year" (Guide 6.1): 2025 Q1–Q4 and 2026 Q1. Each quarter has an `FMLI` file (one row per CU interview: characteristics and weight), an `MTBI` file (one row per expenditure, by UCC and reference month), and a `MEMI` file (one row per member).
- `ce.load(fmli_paths, mtbi_paths, *, memi_paths)` takes the five quarters' files of each kind, in any order. **Confirmed (2026 run):** the 2025 package (`intrvw25/`) names them `fmli251x.csv`, `fmli252.csv`, `fmli253.csv`, `fmli254.csv`, `fmli261.csv` (and the same for `mtbi` and `memi`), and it holds 2025 Q1: `fmli251x` has the February and March 2025 interviews. January 2025 interviews are in the 2024 package, as usual, and have no month in 2025, so nothing is missing. `fmli254` has **only December 2025 interviews**: the Census Bureau collected no CE data in October and November 2025 (the lapse in appropriations; BLS's 2025 release, which "used a weight adjustment approach" for the missing data). See "2026 run, 5C-2".
- Only the needed columns are read. `UCC` is read as text and padded to six digits, so a code with leading zeros (`002120`) matches however the CSV writes it.

### Variables

| Use | Variable | Notes |
| --- | --- | --- |
| CU interview id | `NEWID` (FMLI, MTBI, MEMI) | 8 digits: the CU id (`CUID`, "digits 1-7 of NEWID") then the interview number. A CU interviewed in several quarters has one `NEWID` per interview. |
| Consumer unit | `NEWID // 10` | the first seven digits; `sample_size` counts these |
| Weight | `FINLWT21` (FMLI) | "Calibration final weight for the full sample" |
| Interview month and year | `QINTRVMO`, `QINTRVYR` (FMLI) | give the months in scope |
| Age | `AGE_REF` (FMLI) | "Age of reference person" (`AGE` where `CU_CODE` = 1) |
| Sex | `SEX_REF` (FMLI) | 1 = male, 2 = female |
| Married couple | `FAM_TYPE` (FMLI) in 1–5 | 1 married couple only; 2–4 married couple with own children by the oldest child's age; 5 all other husband and wife families. 6–7 one parent, 8 single consumers, 9 other families. |
| Partner present | `CU_CODE` (MEMI) in (0, 2) | relation to the reference person: 0 unmarried partner, 2 spouse (1 is the reference person) |
| Tenure | `CUTENURE` (FMLI) | 1–3 owned (with, without, or mortgage not reported), **4 rented**, 5 occupied without cash rent, 6 student housing |
| Expenditure | `UCC`, `COST` (MTBI) | `COST` is "total cost of item, including sales tax"; it can be negative (a trade-in allowance) and is summed as is |
| Reference year | `REF_YR` (MTBI) | "Reference Year of this expenditure"; only rows with `REF_YR` = 2025 count |

`REF_MO` (the reference month) and `PUBFLAG` (whether BLS publishes the amount) are not used. Not filtering on `PUBFLAG` matters for groceries: `790210` is in no published grouping, so it may well be flagged unpublished (see Groceries below).

### Couples

A CU is a couple when its family type is a husband and wife family (`FAM_TYPE` 1–5) or any member is the reference person's spouse or unmarried partner (`CU_CODE` 0 or 2 in the member file). The family type alone misses unmarried partners: a cohabiting couple is "other families" (9). Everyone else is single man or single woman by `SEX_REF`. This matches the spec ("a spouse or unmarried partner in it, with or without children or other relatives").

### Calendar-year mean (BLS's method)

From the Guide, section 6.3.1 ("Developing a weighted calendar year estimate"):

- **Months in scope** (`ce.months_in_scope`): an interview covers the three months before it. For an interview in 2025, `QINTRVMO` 1 → 0 months, 2 → 1, 3 → 2, 4–12 → 3; for an interview in 2026 (the fifth quarter), 1 → 3, 2 → 2, 3 → 1. Interviews with 0 months in 2025 are dropped.
- **Spending in the year:** a CU interview's spending in a group is the sum of `COST` over its `MTBI` rows with a UCC in the group and `REF_YR` = 2025. A January 2025 interview's December 2024 purchases don't count; a February 2026 interview's December 2025 ones do.
- **Mean**, per group of households and comparison group: the Guide divides `FINLWT21` by 4 (quarters) and scales it by `MO_SCOPE / 3`, so the population is Σ `FINLWT21` × `MO_SCOPE` / 12 and the aggregate is Σ `FINLWT21` × spending:

```python
annual_mean = (w * spend).sum() / (w * months_in_scope / 12).sum()
monthly = annual_mean / 12
```

Every CU interview in the group is in both sums, including those that spent nothing on the item, so it is the mean over all households, like BLS's published means. For **rent**, both sums are over renters only (`CUTENURE` = 4), the spec's "renters only on both sides". Student housing and CUs that pay no cash rent aren't renters.
- **Inflation:** `value` = `rows.adjust(monthly, cpi_factor)`, a `Decimal` in cents (half to even). Spending is calendar 2025, so `build` computes the factor from the 2025 CPI-U average to the latest month, as for CPS income (Task 6).

### Groups and sample sizes

`groups.expand` on `AGE_REF` and the household type: each age band × couple / single man / single woman, the singles and whole-band fallbacks, and all households. A group with fewer than **200** distinct CUs (`groups.MIN_PERCENTILE_SAMPLE`; the spec reuses 5C's percentile threshold) produces no rows. For rent the count is renters only, so a group can have every row but rent. `sample_size` is distinct CUs (`NEWID // 10`), not CU interviews: a CU interviewed in four quarters counts once. Rows are `rows.ItemRow` with `source` `CE`, `metric` `spending_mean`, `unit` `household`, `item` the comparison group key, `value` the monthly mean, and `percentile` and `share` empty.

### UCC mapping

`ce.GROUP_UCCS`, following the spec's "CE (intent)" column. Every code is an Interview UCC: in the 2024 Interview grouping (`CE-HG-Inter-2024.txt`) and, unless marked, in the 2025 integrated grouping too (as an Interview or Diary source; BLS's integrated tables take some items from the Diary, but the Interview still collects them). Marks: **†** in the 2024 Interview grouping only (missing from the 2025 integrated one because BLS takes that item from the Diary there); **‡** new in the 2025 integrated grouping, as an Interview source; **§** in no grouping, from the dictionary (below). Codes the 2024 grouping marks "through Q20241" were left out (discontinued; their replacements, "new UCC Q20242", are in). Diary-only codes (for example food at home by item, personal care products, nonprescription drugs) are left out: they never appear in `MTBI`.

| `item` | Group | UCCs |
| --- | --- | --- |
| `groceries` | Groceries | 190904 Food prepared by consumer unit on out of town trips; 790210 All grocery purchases, including nonfood § |
| `eating_out` | Eating out | 190902 Catered affairs; 190903 Food on out of town trips; 190905 School meals and board; 790400 Dining out at restaurants, etc. including alcohol † |
| `alcohol` | Alcohol | 200900 Alcoholic beverages purchased on trips; 790330 Beer, wine, other alcohol † |
| `rent` | Rent | 210110 Rent |
| `utilities` | Utilities | 250111 Fuel oil (renter); 250112 Fuel oil (owned home); 250113 Fuel oil (owned vacation); 250114 Fuel oil (rented vacation); 250211 Gas, bottled/tank (renter); 250212 Gas, bottled/tank (owned home); 250213 Gas, bottled/tank (owned vacation); 250214 Gas, bottled/tank (rented vacation); 250911 Coal, wood, and other fuels (renter); 250912 Coal, wood, and other fuels (owned home); 250913 Coal, wood, and other fuels (owned vacation); 250914 Coal, wood, and other fuels (rented vacation); 260111 Electricity (renter); 260112 Electricity (owned home); 260113 Electricity (owned vacation); 260114 Electricity (rented vacation); 260211 Natural gas (renter); 260212 Natural gas (owned home); 260213 Natural gas (owned vacation); 260214 Natural gas (rented vacation); 270102 Cellular phone service; 270104 Phone cards; 270106 Residential telephone including VOIP; 270211 Water/sewer maintenance (renter); 270212 Water/sewer maintenance (owned home); 270213 Water/sewer maintenance (owned vacation); 270214 Water/sewer maintenance (rented vacation); 270310 Cable and satellite television services; 270411 Trash/garbage collection (renter); 270412 Trash/garbage collection (owned home); 270413 Trash/garbage collection (owned vacation); 270414 Trash/garbage collection (rented vacation); 270906 Septic tank cleaning (renter); 270907 Septic tank cleaning (owner); 690114 Computer information services (internet); 690116 Internet services away from home |
| `gas` | Gas | 470111 Gasoline; 470112 Diesel fuel; 470113 Gasoline on out of town trips; 470311 Electric vehicle charging |
| `car_upkeep` | Car upkeep and fees | 470212 Motor oil on out of town trips; 480100 Vehicle parts, accessories, fluid excluding tires; 480110 Tires - purchased, replaced, and installed; 490100 Vehicle maintenance/repair excluding tire purchase; 490900 Auto repair service policy; 520410 Vehicle inspections; 520516 Auto/truck rental; 520531 Parking fees in home city, excluding residence; 520532 Parking fees on out of town trips; 520541 Tolls or electronic toll passes; 520542 Tolls on out of town trips; 520550 Towing charges; 520902 Motorcycle rental; 520903 Aircraft rental; 620114 Automobile service clubs and GPS services |
| `getting_around` | Getting around | 530110 Airline fares; 530210 Intercity bus fares; 530311 Intracity mass transit fares; 530412 Taxi fares and limousine services; 530510 Intercity train fares; 530901 Ship fares; 530902 School bus |
| `car_home_insurance` | Car and home insurance | 220121 Homeowners insurance (owned home); 220122 Homeowners insurance (owned vacation home); 350110 Tenant's insurance; 500110 Vehicle insurance |
| `health_care` | Health care (medical services) | 560110 Physician's services; 560210 Dental services; 560310 Eyecare services; 560330 Lab tests and x-rays; 560410 Non physician services inside the home; 560420 Non physician services outside the home; 570111 Hospital room and services; 570220 Care in convalescent or nursing home; 570240 Medical care in retirement community |
| `clothing` | Clothing | 360110 Men's suits ‡; 420115 Material and supplies for sewing, needlework, and quilting (includes household items); 430110 Watches; 430120 Jewelry; 440110 Shoe repair and other shoe services; 440120 Coin-operated apparel laundry and dry cleaning; 440130 Alteration, repair, and tailoring of apparel and accessories; 440140 Clothing rental; 440150 Watch and jewelry repair; 440210 Apparel laundry and dry cleaning not coin-operated; 440900 Clothing storage; 720110 Adult clothing †; 720210 Children's clothing †; 720310 Clothing gifts † |
| `entertainment` | Entertainment | 270311 Satellite radio services; 310220 Video cassettes, tapes, and discs; 310231 Video game software; 310243 Rental, streaming, and downloading videos; 310340 CDs, records, and audio tapes; 310350 Streaming and downloading audio; 310400 Applications, games, and ringtones for handheld devices; 340610 Repair of televisions, radio, and sound equipment; 340902 Rental of televisions; 340905 Rental of VCR, radio, and sound equipment; 600210 Athletic gear, game tables, and exercise equipment; 600310 Bicycles; 600311 Bike and E-scooter sharing or rental; 600410 Camping equipment; 600420 Hunting and fishing equipment; 600430 Winter sports equipment; 600901 Water sports equipment; 600902 Other sports equipment; 610110 Toys, games, arts and crafts, and tricycles; 610120 Playground equipment; 610130 Musical instruments and accessories; 610140 Stamp and coin collecting; 610210 Film; 610230 Photographic equipment; 610900 Recreation expenses on out of town trips; 620111 Social, recreation, and health club memberships; 620121 Fees for participant sports; 620122 Participant sports on out of town trips; 620212 Movie and other admissions on out of town trips; 620213 Plays, theater, operas, and concerts; 620215 Tickets to movies; 620216 Tickets to parks or museums; 620221 Admission to sporting events; 620222 Admission to sports events on out of town trips; 620310 Fees for recreational lessons; 620320 Photographer fees; 620330 Photo processing; 620903 Other entertainment services on out of town trips; 620904 Rental and repair of musical instruments; 620905 Repair and rental of photographic equipment; 620908 Rental and repair of miscellaneous sports equipment; 620917 Rental of video hardware/accessories; 620918 Rental of video software; 620930 Online gaming services; 680310 Live entertainment for catered affairs; 680320 Rental of party supplies for catered affairs |
| `childcare_education` | Childcare and education | 660001 Educational books, supplies, and other expenditures; 670110 College tuition; 670210 Elementary and high school tuition; 670320 Babysitting, childcare, daycare, preschool; 670410 Vocational and technical school tuition; 670903 Test preparation and tutoring services; 671000 Prepaid tuition |
| `giving` | Giving | 800821 Cash contributions to charities and other organizations; 800831 Cash contributions to churches and other religious organizations; 800841 Cash contribution to educational institutions; 800851 Cash contribution to political organizations; 800861 Other cash gifts |
| `lodging` | Travel lodging | 210210 Lodging on out of town trips |

Choices inside the intent:

- **Groceries:** the Interview no longer asks about food at home. Since 2024 its grocery question is `790210`, "all grocery purchases, including nonfood" (the dictionary's `GROCERCQ`, "Grocery expenditure this quarter", is `SUM (190904, 790210)`, "Updated summary variable taking the place of FDHOME, but including all grocery store purchases"). The list is exactly `GROCERCQ`'s. It includes nonfood items bought at grocery stores, which is close to what the app's Groceries category sees (one card charge per store visit). BLS's published food-at-home figure comes from the Diary instead and counts food only, so it is the wrong yardstick for this group: the 2025 mean here is 48% above it ($9,586 vs $6,491 a year; see "2026 run, 5C-2"), which is the nonfood share of a grocery-store bill, not an error. Stays compared (controller ruling, Dec 24, 2026): the app's Groceries is merchant-based, the whole grocery-store bill, which is what `790210` asks for.
- **Eating out:** BLS's food away from home without meals as pay (`800700`, a non-cash benefit no bank account sees). Since 2023 Q2, `790400` "dining out at restaurants, etc. including alcohol" replaces `790410` (meals at restaurants) and `790420` (alcohol at restaurants and taverns), per the 2023 Interview grouping, so drinks at restaurants count here, not under Alcohol. (The dictionary's `FDXMAPCQ` formula still names `790410` and `790430`; both are marked "through Q20231" in the 2023 grouping and are left out.) The 2025 mean is 21% above BLS's published food away from home ($5,026 vs $4,142 a year), about 15% after the drinks at restaurants that BLS files under Alcoholic beverages. Stays compared (controller ruling, Dec 24, 2026): it is the total spent at restaurants, drinks included, which matches the app's merchant-based Restaurants and Coffee.
- **Alcohol:** BLS's alcoholic beverages (at home, and on trips).
- **Rent:** rent paid (`210110`) only, renters only. Rent as pay (`800710`, non-cash), tenant's insurance (in Car and home insurance), and renters' repairs are left out.
- **Utilities:** BLS's utilities, fuels, and public services, plus internet (`690114`, and `690116` internet away from home), and cable and satellite TV (`270310`), which BLS files under household operations, furnishings, and entertainment. Vacation-home utilities are in, since a household pays them from the same accounts.
- **Car upkeep and fees:** BLS's maintenance and repairs, and from its vehicle rental, leases, licenses, and other charges only the service charges: inspections (`520410`), rentals (`520516`, `520902`, `520903`), parking (`520531`, `520532`), tolls (`520541`, `520542`), towing (`520550`), and service clubs (`620114`). **Left out**, because the app files them in categories that aren't compared: lease payments and fees (`450350` lease payments, `450351` extra fees, `450352` trade-in allowance, `450353` cash down payment, `450354` termination fee; the app's Car payment) and registration, licenses, and vehicle taxes (`510115` registration including property tax, the 2025 code; `520110` state and local registration and `950024` vehicle personal property taxes, its 2024 predecessors; `520310` drivers' licenses; the app's Taxes and government). (Controller ruling, Dec 24, 2026.)
- **Getting around:** BLS's public and other transportation.
- **Car and home insurance:** vehicle insurance, homeowners insurance (home and vacation home), and tenant's insurance.
- **Health care: medical services only** (BLS's medical services: physicians, dental, eye care, lab tests, other practitioners, hospital and nursing care). Health insurance is left out, as the spec says. **Prescription drugs (`540000`) and medical supplies (`550110`, `550340`, `550350`) are left out too:** the Interview doesn't ask about nonprescription drugs and vitamins, so with them the group ran 14% under BLS's published medical services plus drugs plus supplies ($1,852 vs $2,160 a year in 2025), all of it in drugs ($381 vs $672) and supplies ($170 vs $228). Medical services alone match (+3%, $1,301 vs $1,260). On the app's side `health_care` is Medical and Dental and vision; Pharmacy is not compared (`PeerSpending.GROUPS`). (Controller ruling, Dec 24, 2026.)
- **Clothing:** BLS's apparel and services, which also holds jewelry, watches, and clothing care.
- **Home and electronics: not compared.** The Interview misses the Diary's small housewares and miscellaneous household equipment: BLS's household furnishings and equipment codes in the Interview came to $1,790 a year in 2025 against the published $2,355 (−24%), so a typical household would read high. `home_electronics` is not in `GROUP_UCCS`, so it gets no rows and the app's Home and Electronics categories move to "not compared", as for pets and personal care. The Interview codes it held (household furnishings and equipment, computers, and audio and video equipment and its installation, all from the 2024 Interview grouping) are mapped to no group. (Controller ruling, Dec 24, 2026.)
- **Entertainment:** BLS's fees and admissions, audio and video services and media (streaming, games, CDs, rentals, repairs), toys and hobbies, musical instruments, sports and exercise equipment, photography, and entertainment for catered affairs. Boats, campers, other recreational vehicles and their rentals, outboard motors, and docking fees are left out: large purchases the app files elsewhere.
- **Personal care: not compared.** The Interview asks only about personal care services, wigs, and electric appliances (`650310`, `640130`, `640420`); the products (hair, cosmetics, shaving, and hygiene products) are Diary-only. Against the app's Hair and beauty, which holds both, the average would be structurally low, and the spec's rule is never to compare unlike things. (Controller ruling, Dec 24, 2026.)
- **Childcare and education:** babysitting, childcare, daycare, and preschool (`670320`), and BLS's education without student loan interest (`005520`, a debt cost). Adult and elder care are left out.
- **Pets: not compared.** The Interview has pet purchase, supplies and medicine, pet services, and vet services (`610320`, `620410`, `620420`), but pet food (`610310`) is Diary-only, likely the bulk of the app's Pets category. Same reason as personal care. (Controller ruling, Dec 24, 2026.)
- **Giving:** cash contributions to charities, religious organizations, educational institutions, and political organizations, and other cash gifts. Alimony, child support, support for college students, and gifts of securities (BLS's other cash contributions) are left out.
- **Travel lodging:** lodging on out-of-town trips (`210210`). BLS's other lodging also holds owned vacation homes (mortgage interest, taxes) and housing while at school, which aren't the app's Lodging.

**Groups removed (not compared):** `pets`, `personal_care`, and `home_electronics`, as above. They aren't in `GROUP_UCCS`, so they get no rows and the app moves the categories to "not compared" (the spec's no-match path). Every other key in the spec's table has Interview UCCs.

### Gaps (named, not hidden)

- **Interview only:** BLS's published means combine the Interview and the Diary. These come from the Interview alone, so they won't equal BLS's tables for groceries, eating out, or alcohol. Rent, utilities, gas, and vehicle insurance are Interview-sourced in BLS's tables too and should come close; they do (see "2026 run, 5C-2").
- **Groceries include nonfood**, as above, like the app's merchant-based Groceries. **Health care is services only**, so pharmacy spending (prescriptions and nonprescription) isn't compared on either side.
- **Eating out includes school meals and board** (`190905`) **and catered affairs** (`190902`), as BLS's food away from home does. The app may file a school meal plan under Education and a caterer under Events and activities, so households with those compare a little low on Eating out.
- **Bar tabs:** drinks bought with meals are under Eating out (`790400`); the app files a bar under Bars and alcohol. Couples who drink out a lot compare a little high on Alcohol and low on Eating out.
- **Age** is the reference person's at the interview.

### Confirmed in the 2026 run (Task 6)

Before the run, these were the codes only the 2024 Interview grouping or the dictionary backed. Each was checked in the 2025 `MTBI` files (rows with `REF_YR` = 2025; weighted annual means per consumer unit by the calendar-year method, 2025 dollars):

| Code | Rows | Annual mean | Result |
| --- | ---: | ---: | --- |
| `790210` groceries | 41,390 | $9,492 | present; carries Groceries |
| `790400` dining out | 35,215 | $4,436 | present; carries Eating out |
| `790330` beer, wine, other alcohol | 13,880 | $498 | present; carries Alcohol |
| `720110` adult clothing | 29,795 | $1,040 | present |
| `720210` children's clothing | 8,308 | $337 | present |
| `720310` clothing gifts | 8,343 | $232 | present |
| `360110` men's suits | 229 | $29 | present |
| `310333` sound accessories | 258 | $9 | present (Home and electronics, later removed from `GROUP_UCCS`) |

All of these carry `PUBFLAG` 1 (not used in BLS's integrated tables, which take these items from the Diary) except `360110` (2). The pipeline doesn't filter on `PUBFLAG`, as planned.

- **Headers:** every column `ce.load` reads (`NEWID`, `FINLWT21`, `AGE_REF`, `SEX_REF`, `FAM_TYPE`, `CUTENURE`, `QINTRVMO`, `QINTRVYR`; `UCC`, `COST`, `REF_YR`; `CU_CODE`) is in every one of the 15 files, upper case. `FMLI` has 782 columns, `MTBI` 13, `MEMI` 177.
- **Mapped codes with no 2025 rows:** `250114` (fuel oil, rented vacation), `250914` (other fuels, rented vacation), `270104` (phone cards), `520903` (aircraft rental), `570240` (medical care in a retirement community), `690330` and `690350` (installation of satellite and other video equipment; Home and electronics, since removed). All seven are in both the 2024 Interview and 2025 integrated groupings, so they stay in `GROUP_UCCS` (a later edition may have them); they change nothing in 2025. Every group still has its main codes, so no group lost its match.
- **2025 `MTBI` codes with spending in no grouping:** owner's rental equivalence (`910104`–`910107`, not spending), vehicle purchases, down payments, principal, and finance charges (`8701xx`–`8708xx`; the `8704xx` and `8706xx` codes aren't in the dictionary's code list but sit in the same vehicle-purchase range; the app's Car payment and loans, not compared), trade-in allowances (`450116`, `450216`, `460116`, `460907`), expenses of selling a property (`820301`, `820302`, `790830`), and education savings accounts (`920050`). None belongs to a compared group, so none was mapped.

## Output

`uv run python -m peerdata build` writes `backend/src/main/resources/db/migration/R__peer_benchmarks.sql` (a repeatable Flyway migration, ADR 0032) and `output/summary.md`. Rows are sorted (metric, source, unit, age band, type, then rank or percentile; rank depth rows follow the rank shares, by group, rank, then step, and savings depth rows follow those, by group, unit, rank, then step), so a new edition's diff shows only what moved. `peer_rank_basis` gets one row per rank in `ranks.json`: the params the SCF tests read (`rules.basis`), and `{}` for Iron; the backend's `PeerRankBasisTest` fails when any of them differs from `rank_definitions`. `peer_editions.loaded_at` changes only when a source's survey year changes. Every insert names `item` (null for the rank shares and the SIPP and CPS rows; V48 added the column). Rows in dollars carry the CPI-U month they were adjusted to as `dollar_month`: SIPP and CPS cut points, CE `spending_mean`, and the SCF's `debt_holder_median`, `debt_total`, and `asset` rows (`output.DOLLAR_METRICS`). Rank shares, the other shares, and the two ratios (percent) have none. Every edition's `dollar_month` is that month (the SCF's too, since 5C-2, for its dollar rows). Item rows follow the 5C rows, sorted by metric, source, item, group, then percentile.

`build --fixtures` builds from `tests/fixtures/` (with a made-up CPI series, `cpi_small.csv`) and lowers the group minimums to 2 households (shares and the SCF holder medians), 4 records (percentiles), and 1 consumer unit (CE spending, from `tests/fixtures/ce_small/`), so the tiny fixtures produce rows. The committed migration says so in its header until the real run replaces it.

## Downloads

`uv run python -m peerdata download` fetches into `raw/`, one folder per source, and runs nothing it downloads:

- SCF 2025 summary extract, CSV: `https://www.federalreserve.gov/econres/files/scfp2025excel.zip` → `raw/scf_summary/`
- SCF 2025 full public dataset: `https://www.federalreserve.gov/econres/files/scf2025s.zip` → `raw/scf_full/`. The Fed publishes no CSV of it, so the Stata file is read with pandas and only `Y1` and the `X` columns the SCF step uses are written to `raw/scf_full/p25i6_x.csv`.
- SIPP 2025: `https://www2.census.gov/programs-surveys/sipp/data/datasets/2025/pu2025_csv.zip` → `raw/sipp/`
- CPS ASEC 2026: `https://www2.census.gov/programs-surveys/cps/datasets/2026/march/asecpub26csv.zip` → `raw/cps/`
- CE 2025 Interview PUMD, CSV: `https://www.bls.gov/cex/pumd/data/csv/intrvw25.zip` (listed on `https://www.bls.gov/cex/pumd_data.htm`) → `raw/ce/`, fetched last. bls.gov refused scripted requests with HTTP 403 when this was written (Dec 24, 2026); `download` then stops with a message, and the zip is fetched in a browser and unzipped into `raw/ce/` by hand (README.md, "CE download"). `build` reads every `fmli*`, `mtbi*`, and `memi*` CSV under it (`download.ce_files`). The edition check reads `pumd_data.htm` for `csv/intrvwYY.zip` links (the overview page `cex/pumd.htm` links no years).
- CPI-U (`CUUR0000SA0`, not seasonally adjusted) from the BLS public API, `https://api.bls.gov/publicAPI/v2/timeseries/data/`, from 2024 → `raw/cpi/cpi_u.csv` (`month,value`; annual averages and unpublished months left out). No key is needed; set `PEERDATA_BLS_KEY` to use a BLS registration key.

Requests send a plain `User-Agent` (`peer-data-pipeline/0.1`) and no personal contact.

## 2026 run

Run on Dec 23, 2026 with `download` then `build` (default minimums). The downloader worked unchanged. CPI-U runs to **November 2026** (336.040). SIPP factor 1.06475 (from December 2024, 315.605); CPS factor 1.04379 (from the 2025 average over 11 months, with no October 2025 value). Output: **8,746 rows**: SCF 232, SIPP household 3,069, SIPP person 891, CPS household 3,069, CPS person 1,485. That's above the 6–7k estimate because the person (living-with-parents) groups add 24 groups of 99 cut points. Rebuilt on Dec 24, 2026 (`build` only, same raw files) after the student-loan decision below; the SCF shares in the sanity table are from that rebuild.

### Checks on the real files

- **Headers:** every expected column is present in every file. SCF summary and the `.dta` export are upper case; SIPP and CPS are upper case. SCF `Y1` sets in the extract and the full file are identical (21,800 rows, 4,360 households).
- **SCF weights:** `WGT` sums to 26.99M per implicate and 134.96M over all records, so it's already divided by 5 and the all-records sum is the U.S. household count.
- **SCF derived variables** (checked against `bulletin.macro.txt`, 2025 branch): `TOTSPENDNH = 12 × X7790` at its frequency (the codebook asks for spending excluding rent, mortgage and loan payments, investments, and retirement contributions; it *includes* car purchases, so a financed car can partly count twice next to its loan payment). `CCPAY = .025 × CCBAL` is the first term of `TPAY` (no record has `TPAY` < 0.025 × `CCBAL`). `MORTPAY` includes line-of-credit payments only where the line is secured by the home (`PAYLOC1*(X1103=1)` …), so HELOC payments are in. `RETQLIQ = IRAKH + THRIFT + FUTPEN + CURRPEN`. `OTHMA = ANNUIT + TRUSTS`.
- **SCF rate codes:** every rate variable uses −1 for no interest and 0 for inapplicable; no balance with a rate slot has code 0. `X1103/X1114/X1125` are 1 (secured by the home), 5 (no), or 0.
- **SCF loan purposes, fixed:** the public file collapses purposes into codes 1–10 (codebook, MASTER LOAN PURPOSE LIST at `X6723`), so the detailed codes 83, 67, and 78 never appear. Code 1 (home purchase or vacation property) now counts as a mortgage. See the loan table. The fix moved no all-households share at 5 decimals (20 loan records).
- **SCF education-loan rate:** the 2025 codebook asks no interest rate for education loans (`X7801`–`X7970`, `X7179`). The closest item is `X7879` etc. ("Is this loan a federal student loan?"). Since Dec 24, 2026 (maintainer decision) a student loan with no rate counts as covered low-rate debt under Platinum's rule, so the under-35 Platinum share is 12.9% (all households 21.5%). History: the Dec 23, 2026 decision had student loans always fail Platinum (under-35 11.1%, all households 20.6%); ignoring student loans would give 15.3% (all households 22.6%). 36.6% of under-35 households have a student loan. The rebuild changed only SCF Platinum-to-Legend shares; no SIPP or CPS row moved.
- **SIPP households:** 13,919 December residences (`SSUID` + `ERESIDENCEID`, `RIN_UNIV = 1`). Of these, 55 have no interview-time householder and are dropped (0.29% of households, weighted by members' mean weight; 0.16% of persons), and 40 have two householders (split by `SHHADID`). Householders' December `WPFINWGT` sums to 135.3M. `THNETWORTH` equals the sum of December members' `TNETWORTH` in 99.0% of residences. Every residence with more than one `THNETWORTH` value has two householders, so it belongs to the December household. The `_EHC` pointers are blank when not applicable.
- **CPS households:** 53,344 interviewed households (`H_HHTYPE = 1`), each with exactly one householder. `HSUP_WGT` ÷ 100 sums to 137.1M. `HTOTVAL` equals the members' summed `PTOTVAL` in every household. Across 72,979 tax units (`PH_SEQ` + `TAX_ID`), **none** has a nonzero `FEDTAX_AC` or `STATETAX_A` on more than one non-dependent member, so the household sum counts each unit once. 1,702 dependents carry their own tax (dependent filers), which household rows subtract and person rows don't.

### Sanity checks

| Check | Result |
| --- | --- |
| SIPP all-households median net worth, Dec 2024 dollars | $202,530 vs Census *Wealth of Households: 2024* (P70BR-218) $204,900; p10 0 (Census 0); p90 $1.80M (Census $1.81M) |
| SIPP all-households median, Nov 2026 dollars | $215,643.55 |
| CPS all-households median after-tax income, 2025 dollars | $76,008 vs Census's published 2025 post-tax median $76,060 (pre-tax `HTOTVAL` median $87,288) |
| CPS all-households median, Nov 2026 dollars | $79,336.18 |
| SCF shares fall as rank rises in every group; Bronze > Gold in every group | yes (no exceptions) |
| SCF all households (n 4,360) | Bronze 79.6%, Silver 43.8%, Gold 27.3%, Platinum 21.5%, Diamond 19.0%, Master 15.6%, Grandmaster 10.0%, Legend 4.8% |
| SCF couples 35–44 (n 490) | 85.5%, 38.8%, 23.7%, 15.3%, 13.8%, 11.7%, 3.8%, 1.6% |
| SCF singles under 35 (n 321) | 62.7%, 33.9%, 15.4%, 12.5%, 7.1%, 0.8%, 0.3%, 0.1% |
| Single men 75+ have no SCF rows (fallback) | yes |

**Groups under the minimum (no rows, so the app falls back):**
- SCF (100 households): 55–64 single men (99 households) and 75+ single men. The spec expected only 75+ single men to fall back. 55–64 single men use the 55–64 `single` row instead.
- SIPP household and CPS household: none.
- SIPP person (200): single men and women at 35–44 and 45–54 (the `single` and `all` rows remain), and every group 55 and over.
- CPS person (200): single men and women at 55–64 (`single` and `all` remain), and every group 65 and over.

## 2026 run, 5C-2

Run on Dec 24, 2026 with `build` only. SCF, SIPP, CPS, and CPI-U were the Dec 23 downloads; the CE 2025 Interview CSVs were fetched in a browser and unzipped into `raw/ce/intrvw25/` (bls.gov refuses scripted downloads). CPI-U still ends at **November 2026** (336.040), so every edition's `dollar_month` is 2026-11-01 and no 5C row moved. CE and SCF dollar factor: **1.04379** (the 2025 CPI-U average over 11 months, no October 2025 value, to November 2026), the same as CPS's.

**Output: 21,865 rows** (8,746 in 5C): SCF rank shares 232, SIPP 3,960, CPS 4,554 (unchanged), plus **12,667 SCF item rows** and **452 CE rows**. (The first build, with Home and electronics and the wider Health care, had 21,896 rows and 483 CE rows.)

- SCF items: `debt_holder_share` 145 (5 types × 29 groups), `debt_holder_median` 60 (auto 11, card 16, mortgage 12, other 13, student 8 groups with 100+ holders), `debt_total`, `debt_to_income`, `payment_to_income`, and `asset` cash, investments, retirement 1,881 each (19 groups × 99), `asset` home_equity 1,089 (11 owner groups × 99), and `payment_over_40_share`, `saved_share`, `home_ownership` 29 each.
- CE: 14 items × 31 groups (every group has 200+ consumer units; the smallest is 75+ single men, 260), plus rent in 18 groups (renters only; no rows for under-200-renter groups: couples and single men 45 and over, single women 45 and over, single men 35–44). `peer_editions` gains `CE` 2025.

### CE: the 2025 files

- 16,754 CU interviews have at least one month in 2025 (2,807 + 4,150 + 4,354 + 1,316 + 4,127 by quarter file), from 9,925 consumer units.
- **No October or November 2025 interviews** (the shutdown; see Files). Reference months July to October 2025 are covered by fewer interviews (August and September by one of their three), so the weighted CU-years total 114.9M rather than about 138M. The calendar-year mean is a ratio (spending over CU-years), so each interview still counts for the months it covers and the mean stays unbiased in level; summer months weigh a little less in the year. BLS reweighted instead. The close match below for items without seasonality (utilities, vehicle insurance) suggests the effect is small.

### Sanity checks: CE

All households, 2025 dollars, annual (the build's monthly values ÷ 1.04379 × 12). Published: BLS, *Consumer Expenditures in 2025* (Table 1800, region of residence, "All consumer units" column, integrated Interview and Diary).

| Group | Ours | BLS 2025 published | Difference |
| --- | ---: | ---: | --- |
| Utilities, without internet and cable TV | $4,925 | Utilities, fuels, and public services $4,931 | −0.1% |
| Car and home insurance: vehicle insurance (`500110`) | $2,144 | Vehicle insurance $2,153 | −0.4% |
| Getting around | $1,196 | Public and other transportation $1,199 | −0.3% |
| Gas | $2,497 | Gasoline and other fuels $2,503 | −0.2% |
| Rent, renters only | $17,973 | Rented dwellings $6,272 ÷ 35% renters = $17,920 | +0.3% (BLS's line also holds renters' repairs and insurance) |
| Clothing | $1,876 | Apparel and services $2,010 | −6.7% |
| Alcohol | $589 | Alcoholic beverages $630 | −6.4% (ours leaves drinks at restaurants in Eating out) |
| Giving | $1,920 | Cash contributions $2,237 | −14% (ours leaves out alimony, child support, and support for students) |
| Childcare and education, without childcare ($514) | $1,303 | Education $1,583 | −18% (student loan interest `005520` has no `MTBI` rows; Diary items) |
| Health care (medical services only, as built) | $1,301 | Medical services $1,260 | +3.3% |
| Health care with drugs and supplies (first build, not used) | $1,852 | Medical services $1,260 + drugs $672 + medical supplies $228 = $2,160 | −14.3% |
| Eating out | $5,026 | Food away from home $4,142 | +21.3% (definition: restaurants with drinks, see below) |
| Groceries | $9,586 | Food at home $6,491 | +47.7% (definition: the whole grocery-store bill; +30.7% against food at home plus housekeeping supplies, $7,335) |
| Home and electronics, without audio and video ($141; not compared) | $1,790 | Household furnishings and equipment $2,355 | −24.0% |

Entertainment and Travel lodging have no like-for-like published line (BLS's entertainment holds pets and audio/video equipment; its other lodging holds vacation homes and school housing).

**Where the Interview runs off the published figure, and the controller's rulings (Dec 24, 2026; the spec's anti-goal is a comparison that looks bad or good because of a definition gap):**

- **Groceries (+48% against food at home): stays compared.** `790210` is "all grocery purchases, including nonfood", the whole bill at grocery stores, supercenters, and warehouse clubs, which is what the app's merchant-based Groceries holds. Food at home is the Diary's food only, so the gap is the definition of that yardstick, not of the comparison. All households: $833.85/mo in November 2026 dollars.
- **Eating out (+21%; about +15% after drinks at restaurants): stays compared.** It is the total spent at restaurants, drinks included, as the app's merchant-based Restaurants and Coffee are. All households: $437.16/mo.
- **Health care (−14% with drugs and supplies): narrowed to medical services.** The gap was all drugs and supplies; services alone match (+3%). Prescriptions and supplies are left out of `GROUP_UCCS`, and the app's Pharmacy is not compared. All households: $113.17/mo.
- **Home and electronics (−24%): not compared.** No Diary housewares and household equipment; removed from `GROUP_UCCS`.

### Sanity checks: SCF debts and assets

Against *Changes in U.S. Family Finances from 2022 to 2025* (Federal Reserve, October 2026), 2025 dollars. Our medians are averaged across the five implicates.

| Check | Ours | Published |
| --- | --- | --- |
| Median debt, families with debt | $88,540 | $88,100 |
| Share with any debt | 77.0% | 77.0% |
| Median `DEBT`, all households, zeros included (the `debt_total` p50) | $32,420 ($33,839.58 in November 2026 dollars) | not published |
| Homeownership (`home_ownership`) | 65.6% | 65.6% |
| Holders: credit card balance / mortgage on primary residence / student / vehicle | 44.7% / 42.0% / 19.9% / 32.1% | 44.7% / 42.0% / 20.0% / 32.1% |
| Holder medians: card / mortgage / student / vehicle | $3,120 / $183,600 / $25,520 / $17,020 | $3,100 / $183,600 / $25,600 / $17,000 |
| Median payment-to-income, families with debt | 15.4% | 15.4% |
| Payments over 40% of income (`payment_over_40_share`) | 8.6% | 8.6% |
| Retirement accounts held | 54.9% | 54.9% |
| `asset` cash p50 (`LIQ` + `CDS`, all households) | $8,360 | transaction accounts, holders: $8,200 |

- **Holder shares:** cards are the most common debt for all households (44.7%) and in every age band except 35–44 (mortgage 52.8% vs card 51.9%) and 45–54 (mortgage 56.1% vs 48.9%). Student loans are the least common at 65–74 (5.3%) and 75+ (1.3%).
- **Assets by age:** the retirement p50 is non-decreasing from under 35 through 55–64 ($0, $7,118.63, $37,367.58, $45,843.14 in November 2026 dollars); it is $0 at 65–74 and 75+, where fewer than half hold an account (49.0%, 44.6%). The investments p50 is $0 in every band (direct stocks, funds, and bonds outside retirement accounts: 23–31% hold any). Cash p50 rises with age ($4,941 under 35 to $18,579 at 75+).

