package com.rankedfinance.accounts;

/** An estimate as the API sends it: money as decimal strings; low and high may be null. */
public record PropertyEstimateResponse(String value, String low, String high) {}
