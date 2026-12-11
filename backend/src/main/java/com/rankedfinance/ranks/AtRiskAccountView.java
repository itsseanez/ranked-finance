package com.rankedfinance.ranks;

import java.util.UUID;

/**
 * A linked account the owner has to reconnect, named so the warning can point at it. connectionId
 * is its bank connection, where the Reconnect action lives.
 */
public record AtRiskAccountView(UUID id, String name, String institutionName, UUID connectionId) {}
