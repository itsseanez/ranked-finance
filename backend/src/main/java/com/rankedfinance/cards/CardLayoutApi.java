package com.rankedfinance.cards;

import java.util.List;

/** Request and response shapes for the card layout endpoints. */
public final class CardLayoutApi {

    private CardLayoutApi() {}

    /** One page's cards on one device, in order. */
    public record CardLayoutEntry(String page, String device, List<CardItem> cards) {}

    /** Every layout the person has saved; a page without one shows its default. */
    public record CardLayoutsResponse(List<CardLayoutEntry> layouts) {}

    public record SaveCardLayoutRequest(List<CardItem> cards) {}
}
