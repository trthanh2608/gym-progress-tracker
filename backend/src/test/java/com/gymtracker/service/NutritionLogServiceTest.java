package com.gymtracker.service;

import com.gymtracker.dto.NutritionLogRequest;
import com.gymtracker.exception.BadRequestException;
import com.gymtracker.exception.ResourceNotFoundException;
import com.gymtracker.model.NutritionLog;
import com.gymtracker.model.User;
import com.gymtracker.repository.NutritionLogRepository;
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
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NutritionLogServiceTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 16);
    @Mock private NutritionLogRepository logs;
    @Mock private UserRepository users;
    @InjectMocks private NutritionLogService service;
    private User owner;

    @BeforeEach
    void setUp() {
        owner = new User(41L, "alice", "alice@example.com", "synthetic");
        authenticate(new SessionUser(owner.getId(), owner.getUsername(), owner.getEmail()));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listUsesTrustedOwnerAndDescendingDateQuery() {
        List<NutritionLog> owned = List.of(record(10L), record(11L));
        when(logs.findOwnedFiltered(eq(41L), isNull(), isNull(), any())).thenReturn(owned);
        assertEquals(owned, service.getAllNutritionLogs());
        verify(logs).findOwnedFiltered(eq(41L), isNull(), isNull(), any());
        verify(logs, never()).findAll();
    }

    @Test
    void createUsesSessionUserAndStartsWithNoRecordId() {
        when(users.findById(41L)).thenReturn(Optional.of(owner));
        when(logs.save(any(NutritionLog.class))).thenAnswer(invocation -> {
            NutritionLog created = invocation.getArgument(0);
            assertNull(created.getId());
            assertSame(owner, created.getUser());
            created.setId(100L);
            return created;
        });
        NutritionLog result = service.createNutritionLog(validRequest());
        assertEquals(100L, result.getId());
        assertValues(result, DATE, 2100.5, 120.5, 250.5, 70.5);
        verify(users).findById(41L);
    }

    @Test
    void updatePreservesOwnerAndIdAndChangesOnlyAllowedValues() {
        NutritionLog existing = record(10L);
        when(logs.findByIdAndUser_Id(10L, 41L)).thenReturn(Optional.of(existing));
        when(logs.save(existing)).thenReturn(existing);
        NutritionLog result = service.updateNutritionLog(10L,
                new NutritionLogRequest(DATE.plusDays(1), 2200.5, 130.5, 260.5, 80.5));
        assertSame(existing, result);
        assertSame(owner, result.getUser());
        assertEquals(10L, result.getId());
        assertValues(result, DATE.plusDays(1), 2200.5, 130.5, 260.5, 80.5);
        verifyNoInteractions(users);
    }

    @Test
    void getAndDeleteUseOwnedEntityAndNeverUnscopedLookups() {
        NutritionLog existing = record(10L);
        when(logs.findByIdAndUser_Id(10L, 41L)).thenReturn(Optional.of(existing));
        assertSame(existing, service.getNutritionLogById(10L));
        service.deleteNutritionLog(10L);
        verify(logs).delete(existing);
        verify(logs, never()).findById(any());
        verify(logs, never()).existsById(any());
        verify(logs, never()).deleteById(any());
    }

    @ParameterizedTest
    @ValueSource(longs = {20L, 30L, 999L})
    void missingForeignAndOwnerlessRecordsHaveSameGeneric404(Long id) {
        when(logs.findByIdAndUser_Id(id, 41L)).thenReturn(Optional.empty());
        assertEquals("Nutrition log not found", assertThrows(ResourceNotFoundException.class,
                () -> service.getNutritionLogById(id)).getMessage());
        assertEquals("Nutrition log not found", assertThrows(ResourceNotFoundException.class,
                () -> service.updateNutritionLog(id, validRequest())).getMessage());
        assertEquals("Nutrition log not found", assertThrows(ResourceNotFoundException.class,
                () -> service.deleteNutritionLog(id)).getMessage());
        verify(logs, never()).save(any());
        verify(logs, never()).delete(any());
    }

    @ParameterizedTest
    @MethodSource("invalidRequests")
    void invalidCreateAndUpdateDoNotSaveOrPartiallyMutateEntity(NutritionLogRequest request) {
        NutritionLog existing = record(10L);
        when(logs.findByIdAndUser_Id(10L, 41L)).thenReturn(Optional.of(existing));
        assertThrows(BadRequestException.class, () -> service.createNutritionLog(request));
        assertThrows(BadRequestException.class, () -> service.updateNutritionLog(10L, request));
        assertValues(existing, DATE, 2100.5, 120.5, 250.5, 70.5);
        assertSame(owner, existing.getUser());
        verify(logs, never()).save(any());
        verifyNoInteractions(users);
    }

    static Stream<NutritionLogRequest> invalidRequests() {
        Stream<NutritionLogRequest> invalidNumbers = IntStream.range(0, 4).boxed().flatMap(field ->
                Stream.<Double>of(null, -0.1, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
                        .map(value -> {
                            Double[] values = {2100.5, 120.5, 250.5, 70.5};
                            values[field] = value;
                            return new NutritionLogRequest(DATE.plusDays(1), values[0], values[1], values[2], values[3]);
                        }));
        return Stream.concat(Stream.of(null, new NutritionLogRequest(null, 2100.5, 120.5, 250.5, 70.5)),
                invalidNumbers);
    }

    @Test
    void zeroNutritionValuesAreAllowedOnCreateAndUpdate() {
        when(users.findById(41L)).thenReturn(Optional.of(owner));
        when(logs.save(any(NutritionLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(logs.findByIdAndUser_Id(10L, 41L)).thenReturn(Optional.of(record(10L)));
        NutritionLogRequest zero = new NutritionLogRequest(DATE, 0.0, 0.0, 0.0, 0.0);
        assertValues(service.createNutritionLog(zero), DATE, 0.0, 0.0, 0.0, 0.0);
        assertValues(service.updateNutritionLog(10L, zero), DATE, 0.0, 0.0, 0.0, 0.0);
    }

    @Test
    void allServiceMethodsRequireAuthenticatedSessionUserEvenWhenCalledDirectly() {
        SecurityContextHolder.clearContext();
        assertAllMethodsRejectIdentity();
        authenticate("unexpected-principal");
        assertAllMethodsRejectIdentity();
        authenticate(new SessionUser(null, "missing-id", "missing@example.com"));
        assertAllMethodsRejectIdentity();
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.unauthenticated(
                new SessionUser(41L, "alice", "alice@example.com"), null));
        assertAllMethodsRejectIdentity();
        verifyNoInteractions(logs, users);
    }

    @Test
    void deletedAccountCannotCreateUsingStaleSession() {
        when(users.findById(41L)).thenReturn(Optional.empty());
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> service.createNutritionLog(validRequest()));
        verifyNoInteractions(logs);
    }

    private void assertAllMethodsRejectIdentity() {
        assertThrows(AuthenticationCredentialsNotFoundException.class, service::getAllNutritionLogs);
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> service.getNutritionLogById(10L));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> service.createNutritionLog(validRequest()));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> service.updateNutritionLog(10L, validRequest()));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> service.deleteNutritionLog(10L));
    }

    private NutritionLogRequest validRequest() {
        return new NutritionLogRequest(DATE, 2100.5, 120.5, 250.5, 70.5);
    }

    private NutritionLog record(Long id) {
        return new NutritionLog(id, owner, DATE, 2100.5, 120.5, 250.5, 70.5);
    }

    private void assertValues(NutritionLog log, LocalDate date, double calories, double protein, double carbs, double fat) {
        assertEquals(date, log.getLogDate());
        assertEquals(calories, log.getCalories());
        assertEquals(protein, log.getProtein());
        assertEquals(carbs, log.getCarbs());
        assertEquals(fat, log.getFat());
    }

    private void authenticate(Object principal) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                principal, null, AuthorityUtils.createAuthorityList("ROLE_USER")));
    }
}
