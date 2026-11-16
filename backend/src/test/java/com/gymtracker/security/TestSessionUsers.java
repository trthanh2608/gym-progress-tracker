package com.gymtracker.security;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;

public final class TestSessionUsers {

    private TestSessionUsers() { }

    public static RequestPostProcessor sessionUser() {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                new SessionUser(1L, "student", "student@example.com"), null,
                AuthorityUtils.createAuthorityList("ROLE_USER")));
    }
}
