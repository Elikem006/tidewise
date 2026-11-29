package com.tidewise.security;

import com.tidewise.common.ApiException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public final class CurrentCollector {

    private CurrentCollector() {}

    /** The logged-in collector's id. Only call from routes SecurityConfig protects. */
    public static Long id() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a == null || !(a.getPrincipal() instanceof Long id)) {
            throw ApiException.unauthorized("Please log in again.");
        }
        return id;
    }
}
