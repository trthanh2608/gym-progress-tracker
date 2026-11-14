package com.gymtracker.security;

import com.gymtracker.dto.CurrentUserResponse;

import java.io.Serializable;

/** The session principal contains public user details only, never a password/hash or JPA entity. */
public record SessionUser(Long id, String username, String email) implements Serializable {

    public CurrentUserResponse toResponse() {
        return new CurrentUserResponse(id, username, email);
    }
}
