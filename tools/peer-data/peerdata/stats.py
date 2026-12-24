"""Weighted statistics for survey microdata."""

from collections.abc import Callable

import numpy as np
import pandas as pd


def weighted_percentiles(values: pd.Series, weights: pd.Series) -> list[float]:
    """The 99 cut points p1..p99.

    The p-th cut point is the smallest value whose cumulative weight share is at least p/100.
    Rows with a NaN value, or a NaN or non-positive weight, are ignored.
    """
    v = np.asarray(values, dtype=float)
    w = np.asarray(weights, dtype=float)
    keep = ~np.isnan(v) & ~np.isnan(w) & (w > 0)
    v, w = v[keep], w[keep]
    if len(v) == 0:
        raise ValueError("no usable rows")
    order = np.argsort(v, kind="stable")
    v, w = v[order], w[order]
    cum = np.cumsum(w) / w.sum()
    # A tiny tolerance keeps float error from pushing an exact share to the next value.
    targets = np.arange(1, 100) / 100 - 1e-12
    idx = np.minimum(np.searchsorted(cum, targets, side="left"), len(v) - 1)
    return [float(v[i]) for i in idx]


def weighted_share(mask: pd.Series, weights: pd.Series) -> float:
    """The share of total weight on rows where `mask` is true.

    Rows with a NaN or non-positive weight are ignored, as in `weighted_percentiles`.
    """
    w = np.asarray(weights, dtype=float)
    m = np.asarray(mask, dtype=bool)
    keep = ~np.isnan(w) & (w > 0)
    w, m = w[keep], m[keep]
    total = w.sum()
    if total <= 0:
        raise ValueError("no usable weight")
    return float(w[m].sum() / total)


def across_implicates(
    df: pd.DataFrame, implicate_col: str, fn: Callable[[pd.DataFrame], float | list[float]]
) -> float | list[float]:
    """Apply `fn` to each implicate and average the results (element-wise for lists)."""
    results = [fn(sub) for _, sub in df.groupby(implicate_col)]
    if isinstance(results[0], list | tuple | np.ndarray):
        return [float(x) for x in np.mean(np.array(results, dtype=float), axis=0)]
    return float(np.mean(results))
