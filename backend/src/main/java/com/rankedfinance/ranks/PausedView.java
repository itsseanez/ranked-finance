package com.rankedfinance.ranks;

/**
 * A held rank whose rules are all met today, but where one of them still has a countdown from
 * earlier failing days: not a warning, a quiet note. causeRank is the key of the rule at or below
 * the rank with the fewest days left. daysLeft is how many more failing days would lose the rank (1
 * when the next one would, the least it shows), and clearIn how many more met days in a row clear
 * the countdown.
 */
public record PausedView(String rank, String causeRank, int daysLeft, int clearIn) {}
