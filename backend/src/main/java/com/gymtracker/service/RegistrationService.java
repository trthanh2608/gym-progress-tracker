package com.gymtracker.service;

import com.gymtracker.dto.RegistrationRequest;
import com.gymtracker.dto.RegistrationResponse;
import com.gymtracker.exception.BadRequestException;
import com.gymtracker.exception.ConflictException;
import com.gymtracker.exception.RegistrationUnavailableException;
import com.gymtracker.model.User;
import com.gymtracker.repository.UserRepository;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.dao.DataAccessException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class RegistrationService {

    private static final String USERNAME_TAKEN = "Username is already in use";
    private static final String EMAIL_TAKEN = "Email is already in use";
    private static final String USERNAME_INDEX = "uq_users_username_identity";
    private static final String EMAIL_INDEX = "uq_users_email_identity";
    private static final Pattern ACCOUNT_INDEX_SUFFIX = Pattern.compile(" for key '(?:users\\.)?("
            + USERNAME_INDEX + "|" + EMAIL_INDEX + ")'\\z");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Validator validator;

    public RegistrationService(UserRepository userRepository, PasswordEncoder passwordEncoder, Validator validator) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.validator = validator;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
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
        try {
            if (userRepository.existsByUsernameIgnoreCase(username)) {
                throw new ConflictException(USERNAME_TAKEN);
            }
            if (userRepository.existsByEmailIgnoreCase(email)) {
                throw new ConflictException(EMAIL_TAKEN);
            }
        } catch (DataAccessException | TransactionException failure) {
            throw new RegistrationUnavailableException();
        }

        User user = new User(username, email, passwordEncoder.encode(password));
        try {
            // The repository proxy owns the transaction. Flush and commit are inside this call.
            User savedUser = userRepository.saveAndFlush(user);
            return new RegistrationResponse(savedUser.getId(), savedUser.getUsername(), savedUser.getEmail());
        } catch (DataAccessException | TransactionException failure) {
            throw translateWriteFailure(failure);
        }
    }

    private static RuntimeException translateWriteFailure(RuntimeException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getErrorCode() == 1062 && "23000".equals(sql.getSQLState())
                    && sql.getMessage() != null) {
                // Read only the server's final key label. Duplicate values can contain misleading text.
                var key = ACCOUNT_INDEX_SUFFIX.matcher(sql.getMessage());
                if (key.find()) {
                    return new ConflictException(USERNAME_INDEX.equals(key.group(1)) ? USERNAME_TAKEN : EMAIL_TAKEN);
                }
            }
        }
        return new RegistrationUnavailableException();
    }
}
