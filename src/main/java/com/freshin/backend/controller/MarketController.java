package com.freshin.backend.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.freshin.backend.dto.responseDTO.MarketResponseDTO;
import com.freshin.backend.security.SecurityUtils;
import com.freshin.backend.service.MarketService;

@RestController
@RequestMapping("/api/markets")
public class MarketController {

    private final MarketService marketService;
    private final SecurityUtils securityUtils;

    public MarketController(MarketService marketService, SecurityUtils securityUtils) {
        this.marketService = marketService;
        this.securityUtils = securityUtils;
    }

    @GetMapping
    public ResponseEntity<List<MarketResponseDTO>> getMarkets(
            @RequestParam(defaultValue = "false") boolean includeInactive) {
        if (includeInactive) {
            if (!securityUtils.isCurrentUserAdmin()) {
                throw new AccessDeniedException("Admin role required to view inactive markets");
            }
            return ResponseEntity.ok(marketService.getAllMarkets());
        }
        return ResponseEntity.ok(marketService.getActiveMarkets());
    }

    @GetMapping("/{id}")
    public ResponseEntity<MarketResponseDTO> getMarketById(@PathVariable Long id) {
        return ResponseEntity.ok(marketService.getMarketById(id));
    }
}
