package com.gymtracker.service;

import com.gymtracker.config.PasswordConfig;
import com.gymtracker.dto.RegistrationRequest;
import com.gymtracker.dto.RegistrationResponse;
import com.gymtracker.exception.BadRequestException;
import com.gymtracker.exception.ConflictException;
import com.gymtracker.exception.RegistrationUnavailableException;
import com.gymtracker.model.User;
import com.gymtracker.repository.UserRepository;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.TransactionSystemException;

import java.sql.SQLException;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RegistrationServiceTest {

    private static ValidatorFactory validatorFactory;

    @Mock
    private UserRepository userRepository;

    private PasswordEncoder passwordEncoder;
    private RegistrationService registrationService;

    @BeforeAll
    static void createValidator() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
    }

    @AfterAll
    static void closeValidator() {
        validatorFactory.close();
    }

    @BeforeEach
    void setUp() {
        passwordEncoder = spy(new PasswordConfig().passwordEncoder());
        registrationService = new RegistrationService(userRepository, passwordEncoder,
                validatorFactory.getValidator());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("validPasswords")
    void register_validRequest_savesOnlyVerifiableHash(String description, String password) {
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            assertNull(user.getId(), "Registration must create a new user");
            user.setId(42L);
            return user;
        });

        RegistrationResponse response = registrationService.register(
                new RegistrationRequest(" student ", " STUDENT@EXAMPLE.COM ", password));

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(userCaptor.capture());
        User savedUser = userCaptor.getValue();
        assertFalse(password.equals(savedUser.getPassword()), "Raw passwords must never be saved");
        assertTrue(passwordEncoder.matches(password, savedUser.getPassword()),
                "The stored BCrypt hash must verify the original password");
        assertTrue(savedUser.getPassword().startsWith("$2"), "A BCrypt hash must be stored");
        assertFalse(passwordEncoder.matches("Incorrect-test-password", savedUser.getPassword()));
        assertEquals(42L, response.getId());
        assertEquals("student", response.getUsername());
        assertEquals("student@example.com", response.getEmail());
        verify(userRepository).existsByUsernameIgnoreCase("student");
        verify(userRepository).existsByEmailIgnoreCase("student@example.com");
    }

    static Stream<Arguments> validPasswords() {
        return Stream.of(
                Arguments.of("minimum eight characters", "Example8!"),
                Arguments.of("exactly 72 ASCII bytes", "a".repeat(72)),
                Arguments.of("exactly 72 three-byte UTF-8 characters", "\u754c".repeat(24)),
                Arguments.of("exactly 72 emoji UTF-8 bytes", "\ud83d\ude00".repeat(18)),
                Arguments.of("72-byte boundary ending in an emoji", "a".repeat(68) + "\ud83d\ude00"),
                Arguments.of("password whitespace remains significant", "  Example8!  ")
        );
    }

    @ParameterizedTest
    @MethodSource("accountIndexErrors")
    void register_mapsOnlyRecognizedAccountIndexesAfterTheWriteTransaction(String index, String expected) {
        var sql = new SQLException("Duplicate entry 'synthetic account value' for key '" + index + "'", "23000", 1062);
        when(userRepository.saveAndFlush(any(User.class))).thenThrow(new TransactionSystemException("commit failed", sql));

        var response = assertThrows(ConflictException.class, () -> registrationService.register(
                new RegistrationRequest("student", "student@example.com", "Example8!")));

        assertEquals(expected, response.getMessage());
        assertNull(response.getCause());
    }

    static Stream<Arguments> accountIndexErrors() {
        return Stream.of(Arguments.of("users.uq_users_username_identity", "Username is already in use"),
                Arguments.of("users.uq_users_email_identity", "Email is already in use"));
    }

    @ParameterizedTest
    @MethodSource("unrelatedDatabaseErrors")
    void register_sanitizesUnrelatedDatabaseErrorsWithoutClassifyingThemAsDuplicates(SQLException sql) {
        when(userRepository.saveAndFlush(any(User.class))).thenThrow(new DataIntegrityViolationException("write failed", sql));

        var response = assertThrows(RegistrationUnavailableException.class, () -> registrationService.register(
                new RegistrationRequest("student", "student@example.com", "Example8!")));

        assertEquals("Registration is temporarily unavailable", response.getMessage());
        assertNull(response.getCause());
    }

    static Stream<SQLException> unrelatedDatabaseErrors() {
        String recognizedMessage = "Duplicate entry 'synthetic' for key 'users.uq_users_username_identity'";
        return Stream.of(
                new SQLException(recognizedMessage, "23000", 1048),
                new SQLException(recognizedMessage, "23505", 1062),
                new SQLException("Duplicate entry 'text for key 'users.uq_users_username_identity'' "
                        + "for key 'users.uq_users_external_fixture'", "23000", 1062),
                new SQLException("Duplicate entry 'synthetic' for key 'other.uq_users_username_identity'", "23000", 1062));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidRequests")
    void register_invalidRequest_rejectsBeforeDatabaseAccessOrHashing(
            String description, String username, String email, String password) {
        assertThrows(BadRequestException.class, () -> registrationService.register(
                new RegistrationRequest(username, email, password)));

        verifyNoInteractions(userRepository, passwordEncoder);
    }

    static Stream<Arguments> invalidRequests() {
        return Stream.of(
                Arguments.of("missing username", null, "student@example.com", "Example8!"),
                Arguments.of("empty username", "", "student@example.com", "Example8!"),
                Arguments.of("blank username", " \t ", "student@example.com", "Example8!"),
                Arguments.of("oversized username", "a".repeat(256), "student@example.com", "Example8!"),
                Arguments.of("missing email", "student", null, "Example8!"),
                Arguments.of("blank email", "student", "  ", "Example8!"),
                Arguments.of("email without domain", "student", "student@", "Example8!"),
                Arguments.of("email without local part", "student", "@example.com", "Example8!"),
                Arguments.of("email without at sign", "student", "invalid-email", "Example8!"),
                Arguments.of("email with whitespace", "student", "stu dent@example.com", "Example8!"),
                Arguments.of("oversized email", "student", "a".repeat(255) + "@example.com", "Example8!"),
                Arguments.of("missing password", "student", "student@example.com", null),
                Arguments.of("empty password", "student", "student@example.com", ""),
                Arguments.of("blank password", "student", "student@example.com", " ".repeat(8)),
                Arguments.of("short password", "student", "student@example.com", "short7!"),
                Arguments.of("fewer than eight Unicode characters", "student", "student@example.com",
                        "\ud83d\ude00".repeat(4)),
                Arguments.of("73 ASCII bytes", "student", "student@example.com", "a".repeat(73)),
                Arguments.of("74 two-byte UTF-8 bytes", "student", "student@example.com", "\u00e9".repeat(37)),
                Arguments.of("75 three-byte UTF-8 bytes", "student", "student@example.com", "\u754c".repeat(25)),
                Arguments.of("73 bytes ending in an emoji", "student", "student@example.com",
                        "a".repeat(69) + "\ud83d\ude00")
        );
    }

    @Test
    void register_nullRequest_returnsBadRequest() {
        assertThrows(BadRequestException.class, () -> registrationService.register(null));
        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void register_duplicateUsername_rejectsWithoutHashingOrSaving() {
        when(userRepository.existsByUsernameIgnoreCase("Student")).thenReturn(true);

        ConflictException exception = assertThrows(ConflictException.class, () -> registrationService.register(
                new RegistrationRequest(" Student ", "student@example.com", "Example8!")));

        assertEquals("Username is already in use", exception.getMessage());
        verify(userRepository, never()).saveAndFlush(any(User.class));
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void register_duplicateEmail_rejectsWithoutHashingOrSaving() {
        when(userRepository.existsByEmailIgnoreCase("student@example.com")).thenReturn(true);

        ConflictException exception = assertThrows(ConflictException.class, () -> registrationService.register(
                new RegistrationRequest("student", "STUDENT@EXAMPLE.COM", "Example8!")));

        assertEquals("Email is already in use", exception.getMessage());
        verify(userRepository, never()).saveAndFlush(any(User.class));
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void register_encoderFailure_neverSavesPlaintext() {
        PasswordEncoder failingEncoder = org.mockito.Mockito.mock(PasswordEncoder.class);
        when(failingEncoder.encode(any())).thenThrow(new IllegalStateException("Encoder unavailable"));
        RegistrationService service = new RegistrationService(userRepository, failingEncoder,
                validatorFactory.getValidator());

        assertThrows(IllegalStateException.class, () -> service.register(
                new RegistrationRequest("student", "student@example.com", "Example8!")));

        verify(userRepository, never()).saveAndFlush(any(User.class));
    }
}
