package com.gymtracker.security;

import com.gymtracker.model.User;
import com.gymtracker.repository.UserRepository;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.regex.Pattern;

@Component
public class LoginAuthenticationProvider implements AuthenticationProvider {

    public static final String INVALID_CREDENTIALS = "Invalid username or password";
    private static final Pattern BCRYPT = Pattern.compile(
            "\\A\\$2[aby]\\$(0[4-9]|[12][0-9]|3[01])\\$[./A-Za-z0-9]{53}\\z");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final String dummyHash;

    public LoginAuthenticationProvider(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    @Override
    public Authentication authenticate(Authentication authentication) {
        String username = authentication.getName().strip();
        String password = (String) authentication.getCredentials();
        User user = userRepository.findByUsernameIgnoreCase(username).orElse(null);
        boolean hasBcryptPassword = user != null && user.getPassword() != null
                && BCRYPT.matcher(user.getPassword()).matches();

        // Still do BCrypt work for unknown/legacy accounts; never try plaintext comparison.
        boolean matches = passwordEncoder.matches(password, hasBcryptPassword ? user.getPassword() : dummyHash);
        if (!hasBcryptPassword || !matches) {
            throw new BadCredentialsException(INVALID_CREDENTIALS);
        }

        SessionUser principal = new SessionUser(user.getId(), user.getUsername(), user.getEmail());
        return UsernamePasswordAuthenticationToken.authenticated(
                principal, null, AuthorityUtils.createAuthorityList("ROLE_USER"));
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return UsernamePasswordAuthenticationToken.class.isAssignableFrom(authentication);
    }
}
