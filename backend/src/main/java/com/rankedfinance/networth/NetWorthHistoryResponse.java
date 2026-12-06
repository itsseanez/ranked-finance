package com.rankedfinance.networth;

import java.util.List;

public record NetWorthHistoryResponse(String range, List<NetWorthPoint> points) {}
