package com.freshin.backend.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.freshin.backend.dto.responseDTO.AnalyticsReportResponseDTO;
import com.freshin.backend.dto.responseDTO.DashboardOverviewResponseDTO;
import com.freshin.backend.service.DashboardAnalyticsService;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminDashboardController {

    private final DashboardAnalyticsService dashboardAnalyticsService;

    public AdminDashboardController(DashboardAnalyticsService dashboardAnalyticsService) {
        this.dashboardAnalyticsService = dashboardAnalyticsService;
    }

    @GetMapping("/dashboard/overview")
    public ResponseEntity<DashboardOverviewResponseDTO> getOverview() {
        return ResponseEntity.ok(dashboardAnalyticsService.getOverview());
    }

    @GetMapping("/dashboard/analytics")
    public ResponseEntity<AnalyticsReportResponseDTO> getDashboardAnalytics(
            @RequestParam(defaultValue = "30d") String period) {
        return ResponseEntity.ok(dashboardAnalyticsService.getAnalytics(period));
    }

    @GetMapping("/reports/summary")
    public ResponseEntity<AnalyticsReportResponseDTO> getReportsSummary(
            @RequestParam(defaultValue = "30d") String period) {
        return ResponseEntity.ok(dashboardAnalyticsService.getAnalytics(period));
    }
}
