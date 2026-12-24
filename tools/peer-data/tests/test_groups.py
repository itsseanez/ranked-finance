import pandas as pd
import pytest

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


def test_age_band_rejects_missing():
    with pytest.raises(ValueError):
        age_band(float("nan"))
    with pytest.raises(ValueError):
        age_band(None)


def test_expand_keeps_missing_age_only_in_all():
    df = pd.DataFrame({"age": [30, float("nan")], "type": ["couple", "couple"]})
    groups = {(b, t): sub for b, t, sub in expand(df, "age", "type")}
    assert len(groups[("under_35", "couple")]) == 1
    assert sum(len(sub) for (b, t), sub in groups.items() if b != "all" and t == "all") == 1
    assert len(groups[("all", "all")]) == 2
