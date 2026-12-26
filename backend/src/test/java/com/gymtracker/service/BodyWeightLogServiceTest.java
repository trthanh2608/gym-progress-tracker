package com.gymtracker.service;

import com.gymtracker.dto.BodyWeightLogRequest;
import com.gymtracker.exception.BadRequestException;
import com.gymtracker.exception.ResourceNotFoundException;
import com.gymtracker.model.BodyWeightLog;
import com.gymtracker.model.User;
import com.gymtracker.repository.BodyWeightLogRepository;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.security.SessionUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BodyWeightLogServiceTest {

    private static final LocalDate DATE = LocalDate.of(2026, 10, 10);
    private static final BodyWeightLogRequest VALID = new BodyWeightLogRequest(DATE, 59.5);
    @Mock private BodyWeightLogRepository logs;
    @Mock private UserRepository users;
    @InjectMocks private BodyWeightLogService service;
    private User owner;

    @BeforeEach
    void setUp() {
        owner = new User(41L, "student", "student@example.com", "synthetic");
        authenticate(new SessionUser(41L, "student", "student@example.com"));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listUsesSessionOwnerAndDescendingDateQuery() {
        List<BodyWeightLog> records = List.of(new BodyWeightLog(10L, owner, DATE, 59.5),
                new BodyWeightLog(11L, owner, DATE.minusDays(1), 60.0));
        when(logs.findOwnedFiltered(eq(41L), isNull(), isNull(), any())).thenReturn(records);
        assertEquals(records, service.getAllBodyWeightLogs());
        verify(logs).findOwnedFiltered(eq(41L), isNull(), isNull(), any());
        verify(logs, never()).findAll();
    }

    @Test
    void createAlwaysSavesNewEntityWithSessionOwnerAndDecimalWeight() {
        when(users.findById(41L)).thenReturn(Optional.of(owner));
        when(logs.save(any(BodyWeightLog.class))).thenAnswer(invocation -> {
            BodyWeightLog created = invocation.getArgument(0);
            assertNull(created.getId(), "A generated ID must be assigned only when the new entity is saved");
            assertSame(owner, created.getUser());
            created.setId(100L);
            return created;
        });
        BodyWeightLog result = service.createBodyWeightLog(VALID);
        assertEquals(100L, result.getId());
        assertEquals(59.5, result.getWeight());
        assertEquals(DATE, result.getLogDate());
        verify(users).findById(41L);
    }

    @Test
    void updateChangesOnlyWeightAndDateAndPreservesOwnerAndRecordId() {
        BodyWeightLog existing = new BodyWeightLog(10L, owner, DATE.minusDays(1), 60.0);
        when(logs.findByIdAndUser_Id(10L, 41L)).thenReturn(Optional.of(existing));
        when(logs.save(existing)).thenReturn(existing);
        BodyWeightLog updated = service.updateBodyWeightLog(10L, VALID);
        assertSame(existing, updated);
        assertSame(owner, updated.getUser());
        assertEquals(10L, updated.getId());
        assertEquals(59.5, updated.getWeight());
        assertEquals(DATE, updated.getLogDate());
        verifyNoInteractions(users);
    }

    @Test
    void getAndDeleteUseOwnedEntityInsteadOfUnscopedIdLookup() {
        BodyWeightLog existing = new BodyWeightLog(10L, owner, DATE, 59.5);
        when(logs.findByIdAndUser_Id(10L, 41L)).thenReturn(Optional.of(existing));
        assertSame(existing, service.getBodyWeightLogById(10L));
        service.deleteBodyWeightLog(10L);
        verify(logs).delete(existing);
        verify(logs, never()).findById(any());
        verify(logs, never()).existsById(any());
        verify(logs, never()).deleteById(any());
    }

    @ParameterizedTest
    @ValueSource(longs = {20L, 30L, 999L})
    void inaccessibleRecordHasSameGenericErrorForGetUpdateAndDelete(Long id) {
        when(logs.findByIdAndUser_Id(id, 41L)).thenReturn(Optional.empty());
        assertEquals("Body weight log not found", assertThrows(ResourceNotFoundException.class,
                () -> service.getBodyWeightLogById(id)).getMessage());
        assertEquals("Body weight log not found", assertThrows(ResourceNotFoundException.class,
                () -> service.updateBodyWeightLog(id, VALID)).getMessage());
        assertEquals("Body weight log not found", assertThrows(ResourceNotFoundException.class,
                () -> service.deleteBodyWeightLog(id)).getMessage());
        verify(logs, never()).save(any());
        verify(logs, never()).delete(any());
    }

    @ParameterizedTest
    @MethodSource("invalidRequests")
    void invalidCreateAndUpdateCannotSaveOrPartiallyChangeEntity(BodyWeightLogRequest request) {
        BodyWeightLog existing = new BodyWeightLog(10L, owner, DATE, 60.0);
        when(logs.findByIdAndUser_Id(10L, 41L)).thenReturn(Optional.of(existing));
        assertThrows(BadRequestException.class, () -> service.createBodyWeightLog(request));
        assertThrows(BadRequestException.class, () -> service.updateBodyWeightLog(10L, request));
        assertEquals(DATE, existing.getLogDate());
        assertEquals(60.0, existing.getWeight());
        assertSame(owner, existing.getUser());
        verify(logs, never()).save(any());
        verifyNoInteractions(users);
    }

    static Stream<BodyWeightLogRequest> invalidRequests() {
        return Stream.of(null, new BodyWeightLogRequest(null, 59.5),
                new BodyWeightLogRequest(DATE, null), new BodyWeightLogRequest(DATE, 0.0),
                new BodyWeightLogRequest(DATE, -1.0), new BodyWeightLogRequest(DATE, Double.NaN),
                new BodyWeightLogRequest(DATE, Double.POSITIVE_INFINITY),
                new BodyWeightLogRequest(DATE, Double.NEGATIVE_INFINITY));
    }

    @Test
    void allServiceMethodsRequireTrustedPrincipalEvenWithoutHttpFilters() {
        SecurityContextHolder.clearContext();
        assertAllMethodsRejectUntrustedIdentity();
        authenticate("default-mock-user");
        assertAllMethodsRejectUntrustedIdentity();
        authenticate(new SessionUser(null, "missing-id", "missing@example.com"));
        assertAllMethodsRejectUntrustedIdentity();
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.unauthenticated(
                        new SessionUser(41L, "student", "student@example.com"), null));
        assertAllMethodsRejectUntrustedIdentity();
        verifyNoInteractions(logs, users);
    }

    @Test
    void staleSessionCannotCreateForAnAccountThatNoLongerExists() {
        when(users.findById(41L)).thenReturn(Optional.empty());
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> service.createBodyWeightLog(VALID));
        verifyNoInteractions(logs);
    }

    private void assertAllMethodsRejectUntrustedIdentity() {
        assertThrows(AuthenticationCredentialsNotFoundException.class, service::getAllBodyWeightLogs);
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> service.getBodyWeightLogById(10L));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> service.createBodyWeightLog(VALID));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> service.updateBodyWeightLog(10L, VALID));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> service.deleteBodyWeightLog(10L));
    }

    private void authenticate(Object principal) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                principal, null, AuthorityUtils.createAuthorityList("ROLE_USER")));
    }
}
