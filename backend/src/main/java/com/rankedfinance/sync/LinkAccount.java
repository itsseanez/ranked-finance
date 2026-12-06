package com.rankedfinance.sync;

/** One account the user picked in the connect flow, as the frontend reports it before exchange. */
public record LinkAccount(String name, String mask) {}
