package com.freshin.backend.controller;

import java.util.List;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.freshin.backend.dto.requestDTO.MarketRequestDTO;
import com.freshin.backend.dto.responseDTO.MarketResponseDTO;
import com.freshin.backend.service.MarketService;

@RestController
@RequestMapping("/api/admin/markets")
@PreAuthorize("hasRole('ADMIN')")
public class AdminMarketController {

    private final MarketService marketService;

    public AdminMarketController(MarketService marketService) {
        this.marketService = marketService;
    }

    @GetMapping
    public ResponseEntity<List<MarketResponseDTO>> getAllMarkets() {
        return ResponseEntity.ok(marketService.getAllMarkets());
    }

    @GetMapping("/{id}")
    public ResponseEntity<MarketResponseDTO> getMarketById(@PathVariable Long id) {
        return ResponseEntity.ok(marketService.getMarketById(id));
    }

    @PostMapping
    public ResponseEntity<MarketResponseDTO> createMarket(@Valid @RequestBody MarketRequestDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(marketService.createMarket(request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<MarketResponseDTO> updateMarket(
            @PathVariable Long id,
            @Valid @RequestBody MarketRequestDTO request) {
        return ResponseEntity.ok(marketService.updateMarket(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteMarket(@PathVariable Long id) {
        marketService.deleteMarket(id);
        return ResponseEntity.noContent().build();
    }
}
