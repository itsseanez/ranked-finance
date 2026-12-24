"""Average monthly spending per comparison group from the BLS Consumer Expenditure Survey.

Interview PUMD files: one row per consumer unit (CU) per quarterly interview. The variables,
the UCC lists, and the calendar-year method are in METHODS.md ("CE: spending means"). Cite the
U.S. Bureau of Labor Statistics.
"""

from collections.abc import Iterable
from pathlib import Path

import pandas as pd

from peerdata import groups, rows
from peerdata.rows import ItemRow

SURVEY_YEAR = 2025
RENTED = 4  # CUTENURE
MARRIED_FAMILY_TYPES = (1, 2, 3, 4, 5)  # FAM_TYPE: husband and wife families
PARTNER_CODES = (0, 2)  # MEMI CU_CODE: unmarried partner, spouse

FMLI_COLUMNS = [
    "NEWID", "FINLWT21", "AGE_REF", "SEX_REF", "FAM_TYPE", "CUTENURE", "QINTRVMO", "QINTRVYR",
]  # fmt: skip
MTBI_COLUMNS = ["NEWID", "UCC", "COST", "REF_YR"]
MEMI_COLUMNS = ["NEWID", "CU_CODE"]


def _uccs(codes: str) -> frozenset[str]:
    return frozenset(codes.split())


# Interview UCCs per comparison group, from BLS's 2024 Interview and 2025 integrated
# hierarchical groupings (METHODS.md lists each code and where it was confirmed).
GROUP_UCCS: dict[str, frozenset[str]] = {
    "groceries": _uccs("190904 790210"),
    "eating_out": _uccs("190902 190903 190905 790400"),
    "alcohol": _uccs("200900 790330"),
    "rent": _uccs("210110"),
    "utilities": _uccs(
        "250111 250112 250113 250114 250211 250212 250213 250214 250911 250912 250913 250914 "
        "260111 260112 260113 260114 260211 260212 260213 260214 270102 270104 270106 270211 "
        "270212 270213 270214 270310 270411 270412 270413 270414 270906 270907 690114 690116 "
    ),
    "gas": _uccs("470111 470112 470113 470311"),
    "car_upkeep": _uccs(
        "450350 450351 450352 450353 450354 470212 480100 480110 490100 490900 510115 520110 "
        "520310 520410 520516 520531 520532 520541 520542 520550 520902 520903 620114 950024 "
    ),
    "getting_around": _uccs("530110 530210 530311 530412 530510 530901 530902"),
    "car_home_insurance": _uccs("220121 220122 350110 500110"),
    "health_care": _uccs(
        "540000 550110 550340 550350 560110 560210 560310 560330 560410 560420 570111 570220 570240"
    ),
    "clothing": _uccs(
        "360110 420115 430110 430120 440110 440120 440130 440140 440150 440210 440900 720110 "
        "720210 720310 "
    ),
    "home_electronics": _uccs(
        "230117 230118 280110 280120 280140 280210 280220 290110 290120 290210 290310 290320 "
        "290410 290420 290430 290440 300111 300112 300216 300217 300311 300312 300321 300322 "
        "300331 300332 300411 300412 310140 310210 310232 310314 310316 310333 310334 320111 "
        "320120 320130 320150 320221 320232 320233 320330 320345 320370 320410 320420 320511 "
        "320512 320521 320522 320901 320902 320903 320904 340904 430130 690111 690117 690119 "
        "690120 690230 690244 690245 690320 690330 690340 690350 "
    ),
    "entertainment": _uccs(
        "270311 310220 310231 310243 310340 310350 310400 340610 340902 340905 600210 600310 "
        "600311 600410 600420 600430 600901 600902 610110 610120 610130 610140 610210 610230 "
        "610900 620111 620121 620122 620212 620213 620215 620216 620221 620222 620310 620320 "
        "620330 620903 620904 620905 620908 620917 620918 620930 680310 680320 "
    ),
    "personal_care": _uccs("640130 640420 650310"),
    "childcare_education": _uccs("660001 670110 670210 670320 670410 670903 671000"),
    "pets": _uccs("610320 620410 620420"),
    "giving": _uccs("800821 800831 800841 800851 800861"),
    "lodging": _uccs("210210"),
}


def months_in_scope(interview_month: pd.Series, interview_year: pd.Series, year: int) -> pd.Series:
    """How many of an interview's three reference months fall in `year` (0-3).

    An interview covers the three months before the interview month, so interviews in January
    to March of `year` reach back into the year before, and January to March of `year + 1`
    reach back into `year` (BLS's `MO_SCOPE`, PUMD Getting Started Guide 6.3.1).
    """
    month = interview_month.astype(int)
    this_year = (month - 1).clip(upper=3)
    next_year = (4 - month).clip(lower=0)
    return (
        this_year.where(interview_year == year, 0) + next_year.where(interview_year == year + 1, 0)
    ).astype(int)


def _concat(paths: Iterable[Path], columns: list[str], text: tuple[str, ...] = ()) -> pd.DataFrame:
    return pd.concat([rows.read_columns(p, columns, text=text) for p in paths], ignore_index=True)


def load(
    fmli_paths: list[Path],
    mtbi_paths: list[Path],
    *,
    memi_paths: list[Path],
    survey_year: int = SURVEY_YEAR,
) -> pd.DataFrame:
    """One row per CU quarter with at least one reference month in `survey_year`.

    Columns: newid, weight (`FINLWT21`), months_in_scope (1-3), age (`AGE_REF`),
    household_type (couple, single_male, single_female), renter (`CUTENURE` = 4), and one
    float column per `GROUP_UCCS` key: the quarter's `MTBI` spending in that group's UCCs with
    `REF_YR` = `survey_year`. The member files (`MEMI`) find unmarried partners, whom the
    family type doesn't mark.
    """
    fmli = _concat(fmli_paths, FMLI_COLUMNS)
    mtbi = _concat(mtbi_paths, MTBI_COLUMNS, text=("UCC",))
    memi = _concat(memi_paths, MEMI_COLUMNS)

    scope = months_in_scope(fmli["QINTRVMO"], fmli["QINTRVYR"], survey_year)
    fmli = fmli.assign(months_in_scope=scope)[scope > 0]

    partnered = set(memi.loc[memi["CU_CODE"].isin(PARTNER_CODES), "NEWID"])
    couple = fmli["FAM_TYPE"].isin(MARRIED_FAMILY_TYPES) | fmli["NEWID"].isin(partnered)
    out = pd.DataFrame(
        {
            "newid": fmli["NEWID"].astype(int),
            "weight": fmli["FINLWT21"].astype(float),
            "months_in_scope": fmli["months_in_scope"],
            "age": fmli["AGE_REF"],
            "household_type": rows.single_by_sex(fmli["SEX_REF"]).where(~couple, "couple"),
            "renter": fmli["CUTENURE"] == RENTED,
        }
    )

    in_year = mtbi[mtbi["REF_YR"] == survey_year]
    ucc = in_year["UCC"].str.strip().str.zfill(6)
    group_of = {code: item for item, codes in GROUP_UCCS.items() for code in codes}
    item = ucc.map(group_of)
    spend = (
        in_year.assign(item=item)
        .dropna(subset=["item"])
        .pivot_table(index="NEWID", columns="item", values="COST", aggfunc="sum")
    )
    for key in GROUP_UCCS:
        values = spend[key] if key in spend.columns else pd.Series(dtype=float)
        out[key] = out["newid"].map(values).fillna(0.0).astype(float)
    return out.reset_index(drop=True)


def _monthly_mean(sub: pd.DataFrame, item: str) -> float:
    """BLS's calendar-year mean, per month: weighted spending over weighted CU-years, / 12."""
    w = sub["weight"]
    annual = (w * sub[item]).sum() / (w * sub["months_in_scope"] / 12).sum()
    return annual / 12


def spending_rows(
    df: pd.DataFrame,
    *,
    cpi_factor: float,
    min_sample: int = groups.MIN_PERCENTILE_SAMPLE,
    survey_year: int = SURVEY_YEAR,
) -> list[ItemRow]:
    """`spending_mean` per group and comparison group: the monthly mean in the CPI month's
    dollars.

    `df` is `load`'s output. Rent is over renters only. A group (or, for rent, its renters)
    with fewer than `min_sample` distinct CUs (`newid // 10`) has no row; only fixture builds
    lower it.
    """
    usable = df[(df["weight"] > 0) & (df["months_in_scope"] > 0)]
    out = []
    for band, kind, sub in groups.expand(usable, "age", "household_type"):
        for item in GROUP_UCCS:
            among = sub[sub["renter"]] if item == "rent" else sub
            sample = (among["newid"] // 10).nunique()
            if sample < min_sample or sample == 0:  # no renters: nothing to divide by
                continue
            out.append(
                ItemRow(
                    source="CE",
                    survey_year=survey_year,
                    unit="household",
                    age_band=band,
                    household_type=kind,
                    metric="spending_mean",
                    item=item,
                    percentile=None,
                    value=rows.adjust(_monthly_mean(among, item), cpi_factor),
                    share=None,
                    sample_size=sample,
                )
            )
    return out
