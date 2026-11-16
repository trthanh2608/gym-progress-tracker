package com.gymtracker.security;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;

public final class TestSessionUsers {

    private TestSessionUsers() { }

    public static RequestPostProcessor sessionUser() {
        return sessionUser(new SessionUser(1L, "student", "student@example.com"));
    }

    public static RequestPostProcessor sessionUser(SessionUser principal) {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                principal, null,
                AuthorityUtils.createAuthorityList("ROLE_USER")));
    }
}
