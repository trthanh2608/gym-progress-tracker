package com.gymtracker.service;

import com.gymtracker.dto.RegistrationRequest;
import com.gymtracker.dto.RegistrationResponse;
import com.gymtracker.exception.BadRequestException;
import com.gymtracker.exception.ConflictException;
import com.gymtracker.model.User;
import com.gymtracker.repository.UserRepository;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class RegistrationService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Validator validator;

    public RegistrationService(UserRepository userRepository, PasswordEncoder passwordEncoder, Validator validator) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.validator = validator;
    }

    @Transactional
    public RegistrationResponse register(RegistrationRequest request) {
        if (request == null) {
            throw new BadRequestException("Request body cannot be null");
        }
        Set<ConstraintViolation<RegistrationRequest>> violations = validator.validate(request);
        if (!violations.isEmpty()) {
            // Include static validation messages only, never rejected values or the request object.
            throw new BadRequestException(violations.stream()
                    .map(ConstraintViolation::getMessage)
                    .distinct()
                    .sorted()
                    .collect(Collectors.joining("; ")));
        }

        String password = request.getPassword();
        if (password.codePointCount(0, password.length()) < 8) {
            throw new BadRequestException("Password must contain at least 8 characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BadRequestException("Password must not exceed 72 UTF-8 bytes");
        }

        String username = request.getUsername();
        String email = request.getEmail().toLowerCase(Locale.ROOT);
        if (userRepository.existsByUsernameIgnoreCase(username)) {
            throw new ConflictException("Username is already in use");
        }
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new ConflictException("Email is already in use");
        }

        User user = new User(username, email, passwordEncoder.encode(password));
        User savedUser = userRepository.save(user);
        return new RegistrationResponse(savedUser.getId(), savedUser.getUsername(), savedUser.getEmail());
    }
}
