package com.rankedfinance.reports;

import com.rankedfinance.reports.ReportSetupApi.LayoutRequest;
import com.rankedfinance.reports.ReportSetupApi.SaveRequest;
import com.rankedfinance.reports.ReportSetupApi.SavedDetail;
import com.rankedfinance.reports.ReportSetupApi.SavedSummary;
import com.rankedfinance.reports.ReportSetupApi.SetupView;
import com.rankedfinance.reports.ReportSetupApi.UpdateRequest;
import com.rankedfinance.user.CurrentUser;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Reports layout and saved reports. Paths are literal, so they don't clash with {@code
 * /{section}.csv}.
 */
@RestController
@RequestMapping("/api/v1/reports")
class ReportSetupController {

    private final ReportSetupService service;

    ReportSetupController(ReportSetupService service) {
        this.service = service;
    }

    @GetMapping("/layout")
    SetupView getLayout(CurrentUser user) {
        return service.layout(user.id());
    }

    @PutMapping("/layout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void saveLayout(CurrentUser user, @RequestBody LayoutRequest request) {
        service.saveLayout(user.id(), request.setup());
    }

    @GetMapping("/saved")
    List<SavedSummary> listSaved(CurrentUser user) {
        return service.list(user.id());
    }

    @PostMapping("/saved")
    @ResponseStatus(HttpStatus.CREATED)
    SavedSummary createSaved(CurrentUser user, @RequestBody SaveRequest request) {
        return service.create(user.id(), request.name(), request.setup());
    }

    @GetMapping("/saved/{id}")
    SavedDetail getSaved(CurrentUser user, @PathVariable UUID id) {
        return service.get(user.id(), id);
    }

    @PutMapping("/saved/{id}")
    SavedSummary updateSaved(
            CurrentUser user, @PathVariable UUID id, @RequestBody UpdateRequest request) {
        return service.update(user.id(), id, request.name(), request.setup());
    }

    @DeleteMapping("/saved/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteSaved(CurrentUser user, @PathVariable UUID id) {
        service.delete(user.id(), id);
    }
}
