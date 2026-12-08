package com.trustmesh.auth.dto;

import com.trustmesh.auth.entity.Role;

public record CreateUserRequest(
        String fullName,
        String email,
        String password,
        Role role
) {
}
