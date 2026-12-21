package com.krikbuzz.user;

import java.time.Instant;

public record UserResponse(Long id, String email, String username, String displayName, Role role, Instant createdAt) {

    public static UserResponse from(User u) {
        return new UserResponse(u.getId(), u.getEmail(), u.getUsername(), u.getDisplayName(), u.getRole(), u.getCreatedAt());
    }
}
