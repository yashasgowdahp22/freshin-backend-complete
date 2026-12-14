package com.freshin.backend.controller;

import java.util.List;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.freshin.backend.dto.requestDTO.CouponValidationRequestDTO;
import com.freshin.backend.dto.responseDTO.CouponResponseDTO;
import com.freshin.backend.dto.responseDTO.CouponValidationResponseDTO;
import com.freshin.backend.service.CouponService;

@RestController
@RequestMapping("/api/coupons")
public class CouponController {

    private final CouponService couponService;

    public CouponController(CouponService couponService) {
        this.couponService = couponService;
    }

    @GetMapping
    public ResponseEntity<List<CouponResponseDTO>> getAvailableCoupons() {
        return ResponseEntity.ok(couponService.getAvailableCoupons());
    }

    @PostMapping("/validate")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<CouponValidationResponseDTO> validateCoupon(
            @Valid @RequestBody CouponValidationRequestDTO request) {
        return ResponseEntity.ok(couponService.validateCouponForCurrentCart(request));
    }
}
