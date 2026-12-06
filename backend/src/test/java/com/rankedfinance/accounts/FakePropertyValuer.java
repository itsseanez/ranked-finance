package com.rankedfinance.accounts;

import java.util.Optional;

/** A hand-written stand-in for the RentCast lookup: tests set what it answers. */
public class FakePropertyValuer implements PropertyValuer {

    public Optional<PropertyEstimate> answer = Optional.empty();
    public int calls = 0;
    public RuntimeException failure = null;
    // Runs inside the call, to act out something happening while the lookup is in flight.
    public Runnable duringCall = null;

    @Override
    public Optional<PropertyEstimate> estimate(String address) {
        calls++;
        if (duringCall != null) {
            duringCall.run();
        }
        if (failure != null) {
            throw failure;
        }
        return answer;
    }
}
