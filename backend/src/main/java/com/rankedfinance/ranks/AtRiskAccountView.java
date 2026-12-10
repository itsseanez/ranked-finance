package com.rankedfinance.ranks;

import java.util.UUID;

/** A linked account the owner has to reconnect, named so the warning can point at it. */
public record AtRiskAccountView(UUID id, String name, String institutionName) {}
