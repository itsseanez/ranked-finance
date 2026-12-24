import pandas as pd

from peerdata.groups import age_band, expand


def test_age_band_edges():
    assert age_band(34) == "under_35"
    assert age_band(35) == "35_44"
    assert age_band(75) == "75_plus"


def test_expand_yields_fallback_groups():
    df = pd.DataFrame(
        {
            "age": [30, 40, 41, 80],
            "type": ["couple", "single_male", "single_female", "other"],
        }
    )
    groups = {(b, t): sub for b, t, sub in expand(df, "age", "type")}
    assert ("35_44", "single") in groups
    assert ("35_44", "all") in groups
    assert ("all", "all") in groups
    assert len(groups[("35_44", "single")]) == 2
    assert len(groups[("35_44", "all")]) == 2
    assert len(groups[("all", "all")]) == 4
    assert len(groups[("under_35", "couple")]) == 1
