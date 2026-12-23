package com.rankedfinance.accounts;

import com.rankedfinance.user.CurrentUser;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/accounts")
class AssetController {

    private final AssetService service;

    AssetController(AssetService service) {
        this.service = service;
    }

    @GetMapping("/assets/options")
    AssetOptionsResponse options(CurrentUser user) {
        return service.options(user.householdId());
    }

    @PostMapping("/assets/estimate")
    PropertyEstimateResponse estimate(CurrentUser user, @Valid @RequestBody EstimateRequest r) {
        return service.estimate(user.householdId(), r.address());
    }

    @PostMapping("/assets")
    @ResponseStatus(HttpStatus.CREATED)
    AccountResponse create(CurrentUser user, @Valid @RequestBody CreateAssetRequest r) {
        return service.create(user, r);
    }

    @PostMapping("/{id}/revalue")
    AccountResponse revalue(CurrentUser user, @PathVariable UUID id) {
        return service.revalue(user.householdId(), user.id(), id);
    }
}
