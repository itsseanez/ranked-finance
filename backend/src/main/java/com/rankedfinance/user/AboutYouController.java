package com.rankedfinance.user;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Your own About you. The paths read and write the signed-in person's, and there is no path to
 * change anyone else's. Anyone signed in may, guests and people with no household included. The
 * rest of the household sees it read-only in the people list ({@code GET /api/v1/household}).
 */
@RestController
@RequestMapping("/api/v1/me/about")
class AboutYouController {

    private final AboutYouService aboutYou;

    AboutYouController(AboutYouService aboutYou) {
        this.aboutYou = aboutYou;
    }

    @GetMapping
    AboutYou aboutYou(CurrentUser current) {
        return aboutYou.forUser(current.id());
    }

    /** Replaces your About you; a field left out or null is cleared ("prefer not to say"). */
    @PutMapping
    AboutYou saveAboutYou(CurrentUser current, @RequestBody AboutYou body) {
        return aboutYou.save(current.id(), body);
    }
}
