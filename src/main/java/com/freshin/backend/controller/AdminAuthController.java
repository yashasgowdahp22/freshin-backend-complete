package com.freshin.backend.controller;

import java.time.Instant;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.freshin.backend.dto.requestDTO.ChangePasswordRequestDTO;
import com.freshin.backend.dto.requestDTO.ForgotPasswordRequestDTO;
import com.freshin.backend.dto.requestDTO.LoginRequestDTO;
import com.freshin.backend.dto.requestDTO.ResetPasswordRequestDTO;
import com.freshin.backend.dto.requestDTO.VerifyResetTokenRequestDTO;
import com.freshin.backend.dto.responseDTO.LoginResponseDTO;
import com.freshin.backend.dto.responseDTO.UserResponseDTO;
import com.freshin.backend.entity.PortalType;
import com.freshin.backend.service.AuthService;
import com.freshin.backend.service.PasswordResetService;

@RestController
@RequestMapping("/api/admin/auth")
public class AdminAuthController {

    private final AuthService authService;
    private final PasswordResetService passwordResetService;

    public AdminAuthController(AuthService authService, PasswordResetService passwordResetService) {
        this.authService = authService;
        this.passwordResetService = passwordResetService;
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponseDTO> loginAdmin(@Valid @RequestBody LoginRequestDTO request) {
        return ResponseEntity.ok(authService.loginAdmin(request));
    }

    @PostMapping("/logout")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> logoutAdmin(HttpServletRequest request) {
        authService.logout(request.getHeader(HttpHeaders.AUTHORIZATION));
        return ResponseEntity.ok(Map.of(
                "loggedOut", true,
                "timestamp", Instant.now().toString()
        ));
    }

    @GetMapping("/me")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<UserResponseDTO> getCurrentAdmin() {
        return ResponseEntity.ok(authService.getCurrentUser());
    }

    @PostMapping("/change-password")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> changeAdminPassword(
            @Valid @RequestBody ChangePasswordRequestDTO request) {
        authService.changePassword(request);
        return ResponseEntity.ok(Map.of(
                "message", "Password changed successfully",
                "updatedAt", Instant.now().toString()
        ));
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<Map<String, Object>> forgotAdminPassword(
            @Valid @RequestBody ForgotPasswordRequestDTO request) {
        return ResponseEntity.ok(passwordResetService.requestPasswordReset(PortalType.ADMIN, request));
    }

    @PostMapping("/verify-reset-token")
    public ResponseEntity<Map<String, Object>> verifyAdminResetToken(
            @Valid @RequestBody VerifyResetTokenRequestDTO request) {
        return ResponseEntity.ok(passwordResetService.verifyResetToken(PortalType.ADMIN, request));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<Map<String, Object>> resetAdminPassword(
            @Valid @RequestBody ResetPasswordRequestDTO request) {
        return ResponseEntity.ok(passwordResetService.resetPassword(PortalType.ADMIN, request));
    }
}
