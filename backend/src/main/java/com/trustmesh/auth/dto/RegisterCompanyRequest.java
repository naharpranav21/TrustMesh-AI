package com.trustmesh.auth.dto;

public record RegisterCompanyRequest(
        String companyName,
        String slug,
        String fullName,
        String email,
        String password
) {
}
