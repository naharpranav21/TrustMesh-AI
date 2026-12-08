package com.trustmesh.auth.security;

import com.trustmesh.auth.entity.Role;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;

public final class TenantContext {

    private static final ThreadLocal<AuthenticatedUser> CURRENT = new ThreadLocal<>();

    private TenantContext() {
    }

    public static void set(AuthenticatedUser user) {
        CURRENT.set(user);
    }

    public static AuthenticatedUser get() {
        return CURRENT.get();
    }

    public static void clear() {
        CURRENT.remove();
    }

    public static AuthenticatedUser require() {
        AuthenticatedUser user = CURRENT.get();
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        return user;
    }

    public static Long requireOrgId() {
        return require().orgId();
    }

    public static Long requireUserId() {
        return require().userId();
    }

    public static void requireWriteAccess() {
        AuthenticatedUser user = require();
        if (user.role() == Role.AUDITOR) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "AUDITOR role has read-only access"
            );
        }
    }

    public static void requireRole(Role... allowedRoles) {
        AuthenticatedUser user = require();
        boolean allowed = Arrays.stream(allowedRoles).anyMatch(r -> r == user.role());
        if (!allowed) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Only an Admin or Approver can apply fixes. Please log in as Approver."
            );
        }
    }
}
