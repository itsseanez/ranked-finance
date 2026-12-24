/**
 * How you compare (milestone 5C, ADR 0032): who the household is compared with, and its standing
 * against the survey benchmarks the {@code tools/peer-data} pipeline wrote into {@code
 * peer_benchmarks}. The pure classes ({@link com.rankedfinance.peers.PeerGroups}, {@link
 * com.rankedfinance.peers.PeerPercentiles}, {@link com.rankedfinance.peers.PeerIncome}, and 5C-2's
 * spending, debt, asset, ratio, and saved classes) hold the rules; {@link
 * com.rankedfinance.peers.PeerService} reads the household's numbers through other features' public
 * APIs and serves {@code GET /api/v1/peers}. Numbers are computed here, never by the AI, and
 * nothing here changes a rank.
 */
package com.rankedfinance.peers;
