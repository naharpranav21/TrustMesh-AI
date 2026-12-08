package com.trustmesh.auth.controller;

import com.trustmesh.auth.dto.AuthResponse;
import com.trustmesh.auth.dto.CreateUserRequest;
import com.trustmesh.auth.dto.LoginRequest;
import com.trustmesh.auth.dto.RegisterCompanyRequest;
import com.trustmesh.auth.dto.UserProfileResponse;
import com.trustmesh.auth.service.AuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    public AuthResponse login(@RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @PostMapping("/register-company")
    public ResponseEntity<AuthResponse> registerCompany(@RequestBody RegisterCompanyRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.registerCompany(request));
    }

    @GetMapping("/me")
    public UserProfileResponse me() {
        return authService.getCurrentProfile();
    }

    @GetMapping("/users")
    public List<UserProfileResponse> listUsers() {
        return authService.listOrgUsers();
    }

    @PostMapping("/users")
    public ResponseEntity<UserProfileResponse> createUser(@RequestBody CreateUserRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.createOrgUser(request));
    }
}
