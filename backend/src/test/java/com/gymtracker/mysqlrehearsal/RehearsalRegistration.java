package com.gymtracker.mysqlrehearsal;

import com.gymtracker.config.PasswordConfig;
import com.gymtracker.config.SecurityConfig;
import com.gymtracker.controller.AuthController;
import com.gymtracker.exception.ConflictException;
import com.gymtracker.exception.GlobalExceptionHandler;
import com.gymtracker.model.User;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.security.LoginAuthenticationProvider;
import com.gymtracker.service.RegistrationService;
import jakarta.validation.Validator;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.support.DataAccessUtils;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

/** Adapts the real auth flow to the candidate schema without changing the production entity or repository. */
final class RehearsalRegistration implements AutoCloseable {
    private static final String USERNAME_INDEX = "uq_users_username_key";
    private static final String EMAIL_INDEX = "uq_users_email_key";
    private static final Pattern ACCOUNT_INDEX_SUFFIX = Pattern.compile(" for key '(?:users\\.)?("
            + USERNAME_INDEX + "|" + EMAIL_INDEX + ")'\\z");

    private final JdbcTemplate jdbc;
    private final TransactionTemplate writer;
    private final AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext();
    private volatile CyclicBarrier gate;
    final Set<Long> writerConnections = ConcurrentHashMap.newKeySet();
    final MockMvc mvc;

    RehearsalRegistration(DataSource datasource) {
        jdbc = new JdbcTemplate(datasource);
        writer = new TransactionTemplate(new DataSourceTransactionManager(datasource));
        var repo = mock(UserRepository.class);
        when(repo.existsByUsernameIgnoreCase(anyString())).thenAnswer(call ->
                exists("username_key", usernameKey(call.getArgument(0))));
        when(repo.existsByEmailIgnoreCase(anyString())).thenAnswer(call ->
                exists("email_key", emailKey(call.getArgument(0))));
        when(repo.findByUsernameIgnoreCase(anyString())).thenAnswer(call -> find(call.getArgument(0)));
        when(repo.saveAndFlush(any(User.class))).thenAnswer(call -> insert(call.getArgument(0)));
        context.setServletContext(new MockServletContext());
        context.addBeanFactoryPostProcessor(factory -> factory.registerSingleton("rehearsalUserRepository", repo));
        context.register(WebConfiguration.class);
        context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    void raceNextWrites() {
        writerConnections.clear();
        gate = new CyclicBarrier(2);
    }

    void finishRace() {
        gate = null;
    }

    static byte[] usernameKey(String value) {
        return key(trimIdentifier(value));
    }

    static byte[] emailKey(String value) {
        return key(trimIdentifier(value).toLowerCase(Locale.ROOT));
    }

    private static String trimIdentifier(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Missing account identifier");
        }
        return value.strip();
    }

    private static byte[] key(String value) {
        String upper = value.toUpperCase(Locale.ROOT);
        if (upper.isEmpty() || !StandardCharsets.UTF_8.newEncoder().canEncode(upper)) {
            throw new IllegalArgumentException("Invalid account identifier");
        }
        byte[] bytes = upper.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > 2048) {
            throw new IllegalArgumentException("Account identifier is too long");
        }
        return bytes;
    }

    private boolean exists(String column, byte[] key) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM users WHERE " + column + " = ?)",
                Boolean.class, key));
    }

    private Optional<User> find(String username) {
        final byte[] key;
        try {
            key = usernameKey(username);
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
        List<User> users = jdbc.query("SELECT id, username, email, password FROM users WHERE username_key = ?",
                (row, number) -> new User(row.getLong(1), row.getString(2), row.getString(3), row.getString(4)), key);
        return Optional.ofNullable(DataAccessUtils.singleResult(users));
    }

    private User insert(User user) {
        try {
            return writer.execute(transaction -> {
                alignConcurrentWrites();
                var keys = new GeneratedKeyHolder();
                jdbc.update(connection -> {
                    var statement = connection.prepareStatement("""
                            INSERT INTO users (username, email, password, username_key, email_key)
                            VALUES (?, ?, ?, ?, ?)
                            """, Statement.RETURN_GENERATED_KEYS);
                    statement.setString(1, user.getUsername());
                    statement.setString(2, user.getEmail());
                    statement.setString(3, user.getPassword());
                    statement.setBytes(4, usernameKey(user.getUsername()));
                    statement.setBytes(5, emailKey(user.getEmail()));
                    return statement;
                }, keys);
                return new User(keys.getKey().longValue(), user.getUsername(), user.getEmail(), user.getPassword());
            });
        } catch (DataAccessException | TransactionException failure) {
            // The writer transaction has already unwound. Do not attach the raw exception to the response or logs.
            String message = accountConflict(failure);
            if (message != null) {
                throw new ConflictException(message);
            }
            throw new StorageFailure();
        }
    }

    private void alignConcurrentWrites() {
        CyclicBarrier currentGate = gate;
        if (currentGate == null) {
            return;
        }
        writerConnections.add(jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class));
        try {
            currentGate.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Concurrent registration was interrupted");
        } catch (BrokenBarrierException | TimeoutException failure) {
            throw new IllegalStateException("Both writers must pass the lookups before inserting");
        }
    }

    private static String accountConflict(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getErrorCode() == 1062 && "23000".equals(sql.getSQLState())) {
                var index = ACCOUNT_INDEX_SUFFIX.matcher(sql.getMessage() == null ? "" : sql.getMessage());
                if (index.find()) {
                    return USERNAME_INDEX.equals(index.group(1)) ? "Username is already in use" : "Email is already in use";
                }
            }
        }
        return null;
    }

    @Override
    public void close() {
        context.close();
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableWebSecurity
    @Import({AuthController.class, RegistrationService.class, LoginAuthenticationProvider.class, PasswordConfig.class,
            SecurityConfig.class, GlobalExceptionHandler.class, StorageAdvice.class})
    static class WebConfiguration {
        // No Boot, JPA, or transaction proxy around RegistrationService. The fixture writer owns the transaction.
        @Bean
        @Primary
        Validator registrationValidator() {
            return new LocalValidatorFactoryBean();
        }
    }

    private static final class StorageFailure extends RuntimeException { }

    @RestControllerAdvice
    @TestComponent
    static class StorageAdvice {
        @ExceptionHandler(StorageFailure.class)
        @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
        Map<String, Object> storageFailure() {
            String message = "Registration is temporarily unavailable";
            return Map.of("status", 500, "message", message, "error", message);
        }
    }
}
