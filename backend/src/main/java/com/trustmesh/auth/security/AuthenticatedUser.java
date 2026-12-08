package com.trustmesh.auth.security;

import com.trustmesh.auth.entity.Role;

public record AuthenticatedUser(
        Long userId,
        Long orgId,
        String orgName,
        String orgSlug,
        Role role,
        String email,
        String fullName
) {
}
