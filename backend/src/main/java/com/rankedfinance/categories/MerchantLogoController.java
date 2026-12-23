package com.rankedfinance.categories;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.user.CurrentUser;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * A merchant's stored logo, served from our own server so the browser never calls a third party.
 */
@RestController
@RequestMapping("/api/v1/merchant-logos")
class MerchantLogoController {

    private final MerchantLogoRepository logos;

    MerchantLogoController(MerchantLogoRepository logos) {
        this.logos = logos;
    }

    /**
     * The image for an img tag. The browser may keep it for a day; it is private to the household.
     */
    @GetMapping("/{id}")
    ResponseEntity<byte[]> merchantLogo(CurrentUser user, @PathVariable UUID id) {
        byte[] image =
                logos.image(user.householdId(), id)
                        .orElseThrow(
                                () -> new ApiException(ErrorCode.NOT_FOUND, "Logo not found."));
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePrivate())
                .body(image);
    }
}
