import pandas as pd
import pytest

from peerdata.stats import across_implicates, weighted_percentiles, weighted_share


def test_weighted_percentiles_uniform():
    p = weighted_percentiles(pd.Series(range(1, 101)), pd.Series([1] * 100))
    assert len(p) == 99
    assert p[49] == 50
    assert p[0] == 1
    assert p[98] == 99


def test_weighted_percentiles_respects_weights():
    p = weighted_percentiles(pd.Series([10, 20]), pd.Series([3, 1]))
    assert p[49] == 10
    assert p[79] == 20


def test_weighted_percentiles_ignores_bad_rows():
    values = pd.Series([10.0, float("nan"), 20.0, 30.0])
    weights = pd.Series([3.0, 5.0, 1.0, 0.0])
    p = weighted_percentiles(values, weights)
    assert p[49] == 10
    assert p[98] == 20


def test_weighted_share():
    mask = pd.Series([True, False, True, False])
    assert weighted_share(mask, pd.Series([1, 1, 2, 4])) == 3 / 8


def test_across_implicates_averages():
    df = pd.DataFrame({"imp": [1, 2, 3, 4, 5], "x": [10, 11, 12, 13, 14]})
    assert across_implicates(df, "imp", lambda d: d["x"].median()) == 12


def test_across_implicates_averages_lists_elementwise():
    df = pd.DataFrame({"imp": [1, 2], "x": [2, 4]})
    assert across_implicates(df, "imp", lambda d: [d["x"].iloc[0], 1]) == [3, 1]


def test_weighted_share_ignores_bad_weights():
    mask = pd.Series([True, False, True, True])
    weights = pd.Series([1.0, 1.0, float("nan"), -2.0])
    assert weighted_share(mask, weights) == 1 / 2


def test_weighted_share_zero_total_weight_raises():
    with pytest.raises(ValueError):
        weighted_share(pd.Series([True, False]), pd.Series([0.0, float("nan")]))
