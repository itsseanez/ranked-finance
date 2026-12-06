package com.rankedfinance.accounts;

import java.util.Optional;

/** A hand-written stand-in for the RentCast lookup: tests set what it answers. */
public class FakePropertyValuer implements PropertyValuer {

    public Optional<PropertyEstimate> answer = Optional.empty();
    public int calls = 0;

    @Override
    public Optional<PropertyEstimate> estimate(String address) {
        calls++;
        return answer;
    }
}
