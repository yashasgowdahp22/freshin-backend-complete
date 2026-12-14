package com.freshin.backend.controller;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.freshin.backend.dto.requestDTO.ProfileUpdateRequestDTO;
import com.freshin.backend.dto.responseDTO.UserResponseDTO;
import com.freshin.backend.service.UserService;

@RestController
@RequestMapping("/api/profile")
@PreAuthorize("isAuthenticated()")
public class ProfileController {

    private final UserService userService;

    public ProfileController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping
    public ResponseEntity<UserResponseDTO> getProfile() {
        return ResponseEntity.ok(userService.getCurrentProfile());
    }

    @PutMapping
    public ResponseEntity<UserResponseDTO> updateProfile(@Valid @RequestBody ProfileUpdateRequestDTO request) {
        return ResponseEntity.ok(userService.updateCurrentProfile(request));
    }

    @PatchMapping
    public ResponseEntity<UserResponseDTO> patchProfile(@Valid @RequestBody ProfileUpdateRequestDTO request) {
        return ResponseEntity.ok(userService.updateCurrentProfile(request));
    }
}
