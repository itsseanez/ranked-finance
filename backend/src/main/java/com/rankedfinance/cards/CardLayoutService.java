package com.rankedfinance.cards;

import com.rankedfinance.cards.CardLayoutApi.CardLayoutEntry;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Each person's card layouts: checked on write (see {@link CardLayoutPages}), stored as sent. */
@Service
public class CardLayoutService {

    private final CardLayoutRepository repo;

    public CardLayoutService(CardLayoutRepository repo) {
        this.repo = repo;
    }

    public List<CardLayoutEntry> findAll(UUID userId) {
        return repo.findAll(userId);
    }

    public void save(UUID userId, String page, String device, List<CardItem> cards) {
        CardLayoutPages.validateDevice(device);
        repo.save(userId, page, device, CardLayoutPages.validateCards(page, cards));
    }

    /** Back to the default: the page has no stored layout. */
    public void reset(UUID userId, String page, String device) {
        CardLayoutPages.validatePage(page);
        CardLayoutPages.validateDevice(device);
        repo.delete(userId, page, device);
    }
}
