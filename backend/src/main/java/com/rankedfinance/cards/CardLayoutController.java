package com.rankedfinance.cards;

import com.rankedfinance.cards.CardLayoutApi.CardLayoutsResponse;
import com.rankedfinance.cards.CardLayoutApi.SaveCardLayoutRequest;
import com.rankedfinance.user.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in person's card layouts for Home and the Reports tabs. */
@RestController
@RequestMapping("/api/v1/card-layouts")
class CardLayoutController {

    private final CardLayoutService service;

    CardLayoutController(CardLayoutService service) {
        this.service = service;
    }

    @GetMapping
    CardLayoutsResponse getCardLayouts(CurrentUser user) {
        return new CardLayoutsResponse(service.findAll(user.id()));
    }

    @PutMapping("/{page}/{device}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void saveCardLayout(
            CurrentUser user,
            @PathVariable String page,
            @PathVariable String device,
            @RequestBody SaveCardLayoutRequest request) {
        service.save(user.id(), page, device, request.cards());
    }

    @DeleteMapping("/{page}/{device}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resetCardLayout(CurrentUser user, @PathVariable String page, @PathVariable String device) {
        service.reset(user.id(), page, device);
    }
}
