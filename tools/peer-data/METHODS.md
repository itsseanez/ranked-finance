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
