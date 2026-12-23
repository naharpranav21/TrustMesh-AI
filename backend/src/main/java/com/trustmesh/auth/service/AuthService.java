package com.trustmesh.auth.service;

import com.trustmesh.auth.dto.AuthResponse;
import com.trustmesh.auth.dto.CreateUserRequest;
import com.trustmesh.auth.dto.LoginRequest;
import com.trustmesh.auth.dto.RegisterCompanyRequest;
import com.trustmesh.auth.dto.UserProfileResponse;
import com.trustmesh.auth.entity.AppUser;
import com.trustmesh.auth.entity.Organization;
import com.trustmesh.auth.entity.Role;
import com.trustmesh.auth.repository.AppUserRepository;
import com.trustmesh.auth.repository.OrganizationRepository;
import com.trustmesh.auth.security.AuthenticatedUser;
import com.trustmesh.auth.security.JwtTokenService;
import com.trustmesh.auth.security.TenantContext;
import com.trustmesh.crypto.CryptoUtils;
import com.trustmesh.crypto.CryptoUtils.RsaKeyPairPem;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final OrganizationRepository organizationRepository;
    private final AppUserRepository userRepository;
    private final JwtTokenService jwtTokenService;

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        if (request == null || isBlank(request.email()) || isBlank(request.password())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email and password are required");
        }

        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        AppUser user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password"));

        if (!CryptoUtils.verifyPassword(request.password(), user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }

        Organization org = organizationRepository.findById(user.getOrgId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Organization not found"));

        return buildAuthResponse(user, org);
    }

    @Transactional
    public AuthResponse registerCompany(RegisterCompanyRequest request) {
        if (request == null || isBlank(request.companyName()) || isBlank(request.fullName())
                || isBlank(request.email()) || isBlank(request.password())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "companyName, fullName, email, and password are required"
            );
        }

        if (request.password().length() < 8) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password must be at least 8 characters");
        }

        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        if (!EMAIL_PATTERN.matcher(normalizedEmail).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Please provide a valid email address");
        }
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email is already registered: " + normalizedEmail);
        }

        String resolvedSlug = resolveSlug(request.slug(), request.companyName());
        if (organizationRepository.existsBySlugIgnoreCase(resolvedSlug)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Organization slug already exists: " + resolvedSlug);
        }

        RsaKeyPairPem keyPair = CryptoUtils.generateRsaKeyPair();
        Instant now = Instant.now();

        Organization org = organizationRepository.save(Organization.builder()
                .name(request.companyName().trim())
                .slug(resolvedSlug)
                .rsaPublicKey(keyPair.publicKeyPem())
                .rsaPrivateKey(keyPair.privateKeyPem())
                .createdAt(now)
                .build());

        AppUser admin = userRepository.save(AppUser.builder()
                .orgId(org.getId())
                .fullName(request.fullName().trim())
                .email(normalizedEmail)
                .passwordHash(CryptoUtils.hashPassword(request.password()))
                .role(Role.ORG_ADMIN)
                .createdAt(now)
                .build());

        return buildAuthResponse(admin, org);
    }

    @Transactional(readOnly = true)
    public UserProfileResponse getCurrentProfile() {
        AuthenticatedUser current = TenantContext.require();
        AppUser user = userRepository.findById(current.userId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));
        Organization org = organizationRepository.findById(current.orgId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Organization not found"));
        return toProfile(user, org);
    }

    @Transactional(readOnly = true)
    public List<UserProfileResponse> listOrgUsers() {
        TenantContext.requireRole(Role.ORG_ADMIN);
        AuthenticatedUser current = TenantContext.require();
        Organization org = organizationRepository.findById(current.orgId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found"));

        return userRepository.findByOrgIdOrderByCreatedAtDesc(current.orgId()).stream()
                .map(user -> toProfile(user, org))
                .toList();
    }

    @Transactional
    public UserProfileResponse createOrgUser(CreateUserRequest request) {
        TenantContext.requireRole(Role.ORG_ADMIN);
        AuthenticatedUser current = TenantContext.require();

        if (request == null || isBlank(request.fullName()) || isBlank(request.email())
                || isBlank(request.password()) || request.role() == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "fullName, email, password, and role are required"
            );
        }

        if (request.password().length() < 8) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password must be at least 8 characters");
        }

        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        if (!EMAIL_PATTERN.matcher(normalizedEmail).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Please provide a valid email address");
        }
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email is already registered: " + normalizedEmail);
        }

        Organization org = organizationRepository.findById(current.orgId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found"));

        AppUser created = userRepository.save(AppUser.builder()
                .orgId(org.getId())
                .fullName(request.fullName().trim())
                .email(normalizedEmail)
                .passwordHash(CryptoUtils.hashPassword(request.password()))
                .role(request.role())
                .createdAt(Instant.now())
                .build());

        return toProfile(created, org);
    }

    private AuthResponse buildAuthResponse(AppUser user, Organization org) {
        AuthenticatedUser principal = new AuthenticatedUser(
                user.getId(),
                org.getId(),
                org.getName(),
                org.getSlug(),
                user.getRole(),
                user.getEmail(),
                user.getFullName()
        );
        String token = jwtTokenService.generateToken(principal);
        return new AuthResponse(token, toProfile(user, org));
    }

    private UserProfileResponse toProfile(AppUser user, Organization org) {
        return new UserProfileResponse(
                user.getId(),
                org.getId(),
                org.getName(),
                org.getSlug(),
                user.getFullName(),
                user.getEmail(),
                user.getRole().name(),
                user.getCreatedAt()
        );
    }

    private String resolveSlug(String suppliedSlug, String companyName) {
        String raw = !isBlank(suppliedSlug) ? suppliedSlug : companyName;
        String slug = raw.trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (slug.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid organization slug");
        }
        return slug;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
