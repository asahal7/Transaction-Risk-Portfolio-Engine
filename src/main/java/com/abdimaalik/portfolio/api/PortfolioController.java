package com.abdimaalik.portfolio.api;

import com.abdimaalik.portfolio.model.AuditEntry;
import com.abdimaalik.portfolio.model.Page;
import com.abdimaalik.portfolio.model.PortfolioSummary;
import com.abdimaalik.portfolio.service.PortfolioService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
class PortfolioController {

    private final PortfolioService portfolio;

    PortfolioController(PortfolioService portfolio) {
        this.portfolio = portfolio;
    }

    @GetMapping("/portfolio")
    PortfolioSummary summary() {
        return portfolio.getSummary();
    }

    /** Oldest first. */
    @GetMapping("/audit-log")
    Page<AuditEntry> auditLog(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return portfolio.getAuditLog(page, size);
    }
}
