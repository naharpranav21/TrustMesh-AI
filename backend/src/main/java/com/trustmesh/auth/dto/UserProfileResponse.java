package com.trustmesh.auth.dto;

import java.time.Instant;

public record UserProfileResponse(
        Long id,
        Long orgId,
        String orgName,
        String orgSlug,
        String fullName,
        String email,
        String role,
        Instant createdAt
) {
}
