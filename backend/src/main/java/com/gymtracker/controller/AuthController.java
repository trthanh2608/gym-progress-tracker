package com.gymtracker.controller;

import com.gymtracker.dto.RegistrationRequest;
import com.gymtracker.dto.RegistrationResponse;
import com.gymtracker.dto.CsrfResponse;
import com.gymtracker.dto.CurrentUserResponse;
import com.gymtracker.dto.LoginRequest;
import com.gymtracker.exception.BadRequestException;
import com.gymtracker.exception.ConflictException;
import com.gymtracker.exception.RegistrationUnavailableException;
import com.gymtracker.security.SecurityAuditLogger;
import com.gymtracker.security.SessionUser;
import com.gymtracker.service.RegistrationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final RegistrationService registrationService;
    private final AuthenticationManager authenticationManager;
    private final SessionAuthenticationStrategy sessionAuthenticationStrategy;
    private final HttpSessionSecurityContextRepository securityContextRepository;
    private final SecurityAuditLogger auditLogger;

    public AuthController(RegistrationService registrationService, AuthenticationManager authenticationManager,
            SessionAuthenticationStrategy sessionAuthenticationStrategy,
            HttpSessionSecurityContextRepository securityContextRepository,
            ObjectProvider<SecurityAuditLogger> auditLoggerProvider) {
        this.registrationService = registrationService;
        this.authenticationManager = authenticationManager;
        this.sessionAuthenticationStrategy = sessionAuthenticationStrategy;
        this.securityContextRepository = securityContextRepository;
        this.auditLogger = auditLoggerProvider.getIfAvailable(SecurityAuditLogger::new);
    }

    @PostMapping("/register")
    public ResponseEntity<RegistrationResponse> register(
            @RequestBody RegistrationRequest request, HttpServletRequest servletRequest) {
        try {
            RegistrationResponse created = registrationService.register(request);
            auditLogger.registrationSuccess(servletRequest, created.getId());
            return ResponseEntity.status(HttpStatus.CREATED).body(created);
        } catch (BadRequestException ex) {
            auditLogger.registrationFailure(servletRequest, "validation_failed");
            throw ex;
        } catch (ConflictException ex) {
            auditLogger.registrationFailure(servletRequest, "conflict");
            throw ex;
        } catch (RegistrationUnavailableException ex) {
            auditLogger.registrationFailure(servletRequest, "unavailable");
            throw ex;
        } catch (RuntimeException ex) {
            auditLogger.registrationFailure(servletRequest, "unexpected");
            throw ex;
        } finally {
            if (request != null) {
                request.setPassword(null);
            }
        }
    }

    @GetMapping("/csrf")
    public CsrfResponse csrf(CsrfToken token) {
        // Reading the deferred token creates a session if necessary. Security adds no-cache headers.
        return new CsrfResponse(token.getHeaderName(), token.getToken());
    }

    @PostMapping("/login")
    public CurrentUserResponse login(@Valid @RequestBody LoginRequest request,
            HttpServletRequest servletRequest, HttpServletResponse servletResponse) {
        UsernamePasswordAuthenticationToken credentials = UsernamePasswordAuthenticationToken.unauthenticated(
                request.getUsername(), request.getPassword());
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(credentials);
        } catch (BadCredentialsException ex) {
            auditLogger.loginFailure(servletRequest);
            throw ex;
        } catch (RuntimeException ex) {
            auditLogger.loginUnexpectedFailure(servletRequest, ex);
            throw ex;
        } finally {
            credentials.eraseCredentials();
            request.setPassword(null);
        }

        sessionAuthenticationStrategy.onAuthentication(authentication, servletRequest, servletResponse);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        // Spring Security 6 requires an explicit save for a controller-based login.
        securityContextRepository.saveContext(context, servletRequest, servletResponse);
        SessionUser sessionUser = (SessionUser) authentication.getPrincipal();
        auditLogger.loginSuccess(servletRequest, sessionUser.id());
        return sessionUser.toResponse();
    }

    @GetMapping("/me")
    public CurrentUserResponse me(@AuthenticationPrincipal SessionUser user) {
        if (user == null) {
            throw new AuthenticationCredentialsNotFoundException("Authentication required");
        }
        return user.toResponse();
    }

    // POST /logout is handled by Spring Security's LogoutFilter, including CSRF and invalidation.
}
