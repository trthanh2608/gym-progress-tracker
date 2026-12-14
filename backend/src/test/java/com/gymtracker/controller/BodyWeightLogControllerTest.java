package com.gymtracker.controller;

import com.gymtracker.config.SecurityConfig;
import com.gymtracker.exception.GlobalExceptionHandler;
import com.gymtracker.model.BodyWeightLog;
import com.gymtracker.model.User;
import com.gymtracker.repository.BodyWeightLogRepository;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.security.LoginAuthenticationProvider;
import com.gymtracker.security.SessionUser;
import com.gymtracker.service.BodyWeightLogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static com.gymtracker.security.TestSessionUsers.sessionUser;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real security chain, controller, and service; all persistence uses synthetic in-memory fixtures. */
@WebMvcTest(BodyWeightLogController.class)
@Import({GlobalExceptionHandler.class, SecurityConfig.class, BodyWeightLogService.class})
class BodyWeightLogControllerTest {

    private static final SessionUser A = new SessionUser(41L, "alice", "alice@example.com");
    private static final SessionUser B = new SessionUser(82L, "bob", "bob@example.com");
    private static final String BASE = "/api/body-weight-logs";
    private static final String VALID = "{\"weight\":59.5,\"logDate\":\"2026-10-10\"}";
    private static final String NOT_FOUND = "{\"status\":404,\"message\":\"Body weight log not found\","
            + "\"error\":\"Body weight log not found\"}";

    @Autowired private MockMvc mvc;
    @MockitoBean private LoginAuthenticationProvider loginAuthenticationProvider;
    @MockitoBean private BodyWeightLogRepository logs;
    @MockitoBean private UserRepository users;
    private final Map<Long, BodyWeightLog> records = new HashMap<>();
    private User alice;
    private User bob;
    private long nextId;

    @BeforeEach
    void setUp() {
        alice = new User(A.id(), A.username(), A.email(), "synthetic-hash-a");
        bob = new User(B.id(), B.username(), B.email(), "synthetic-hash-b");
        records.clear();
        records.put(10L, new BodyWeightLog(10L, alice, LocalDate.of(2026, 10, 10), 59.5));
        records.put(11L, new BodyWeightLog(11L, alice, LocalDate.of(2026, 10, 9), 60.0));
        records.put(20L, new BodyWeightLog(20L, bob, LocalDate.of(2026, 10, 10), 80.5));
        records.put(30L, new BodyWeightLog(30L, null, LocalDate.of(2026, 10, 10), 70.0));
        nextId = 100L;

        when(logs.findByUser_IdOrderByLogDateDesc(anyLong())).thenAnswer(invocation -> {
            Long ownerId = invocation.getArgument(0);
            return records.values().stream().filter(log -> ownedBy(log, ownerId))
                    .sorted(Comparator.comparing(BodyWeightLog::getLogDate).reversed()).toList();
        });
        when(logs.findByIdAndUser_Id(anyLong(), anyLong())).thenAnswer(invocation -> {
            BodyWeightLog log = records.get(invocation.<Long>getArgument(0));
            return Optional.ofNullable(log).filter(record -> ownedBy(record, invocation.getArgument(1)));
        });
        when(users.findById(anyLong())).thenAnswer(invocation -> {
            Long id = invocation.getArgument(0);
            return Optional.ofNullable(A.id().equals(id) ? alice : B.id().equals(id) ? bob : null);
        });
        when(logs.save(any(BodyWeightLog.class))).thenAnswer(invocation -> {
            BodyWeightLog log = invocation.getArgument(0);
            if (log.getId() == null) log.setId(nextId++);
            records.put(log.getId(), log);
            return log;
        });
        doAnswer(invocation -> {
            BodyWeightLog log = invocation.getArgument(0);
            records.remove(log.getId());
            return null;
        }).when(logs).delete(any(BodyWeightLog.class));
    }

    @Test
    void usersListOnlyTheirOwnRecordsInDescendingDateOrder() throws Exception {
        mvc.perform(get(BASE).with(sessionUser(A))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(10)).andExpect(jsonPath("$[1].id").value(11));
        mvc.perform(get(BASE).with(sessionUser(B))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(20));
        verify(logs).findByUser_IdOrderByLogDateDesc(A.id());
        verify(logs).findByUser_IdOrderByLogDateDesc(B.id());
    }

    @Test
    void accountWithoutRecordsGetsEmptyArray() throws Exception {
        mvc.perform(get(BASE).with(sessionUser(new SessionUser(99L, "new", "new@example.com"))))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
    }

    @Test
    void ownerCanGetRecordWithExistingResponseFieldsAndDecimalWeight() throws Exception {
        mvc.perform(get(BASE + "/10").with(sessionUser(A))).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(10)).andExpect(jsonPath("$.weight").value(59.5))
                .andExpect(jsonPath("$.logDate").value("2026-10-10"))
                .andExpect(jsonPath("$.measurementDate").value("2026-10-10"))
                .andExpect(jsonPath("$.user.id").value(A.id()))
                .andExpect(jsonPath("$.user.password").doesNotExist());
    }

    @ParameterizedTest
    @CsvSource({"GET, 20", "PUT, 20", "DELETE, 20", "GET, 30", "PUT, 30", "DELETE, 30",
            "GET, 999", "PUT, 999", "DELETE, 999"})
    void foreignOwnerlessAndMissingRecordsHaveIdentical404(String method, Long id) throws Exception {
        mvc.perform(request(HttpMethod.valueOf(method), BASE + "/" + id).with(sessionUser(A)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isNotFound()).andExpect(content().json(NOT_FOUND));
        verify(logs).findByIdAndUser_Id(id, A.id());
        verify(logs, never()).save(any());
        verify(logs, never()).delete(any());
        assertEquals(4, records.size());
        assertSame(bob, records.get(20L).getUser());
        assertEquals(80.5, records.get(20L).getWeight());
        assertNull(records.get(30L).getUser());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ",\"userId\":82", ",\"user\":{\"id\":82}",
            ",\"id\":20,\"userId\":82,\"user\":{\"id\":82}"})
    void createUsesSessionOwnerAndNewIdDespiteClientSuppliedIdentity(String extraFields) throws Exception {
        String payload = VALID.substring(0, VALID.length() - 1) + extraFields + "}";
        mvc.perform(post(BASE).with(sessionUser(A)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(100))
                .andExpect(jsonPath("$.user.id").value(A.id()))
                .andExpect(jsonPath("$.weight").value(59.5))
                .andExpect(jsonPath("$.logDate").value("2026-10-10"));
        assertEquals(5, records.size());
        assertSame(alice, records.get(100L).getUser());
        assertEquals(80.5, records.get(20L).getWeight());
        assertSame(bob, records.get(20L).getUser());
        verify(users).findById(A.id());
        verify(users, never()).findById(B.id());
    }

    @ParameterizedTest
    @ValueSource(strings = {"logDate", "measurementDate", "date"})
    void existingDateNamesAreAccepted(String dateField) throws Exception {
        mvc.perform(post(BASE).with(sessionUser(B)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"weight\":59.5,\"" + dateField + "\":\"2026-10-10\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.user.id").value(B.id()))
                .andExpect(jsonPath("$.logDate").value("2026-10-10"));
    }

    @Test
    void legacyEntityShapedRequestWithBothDateFieldsStillWorks() throws Exception {
        mvc.perform(post(BASE).with(sessionUser(A)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":20,\"user\":{\"id\":82},\"weight\":59.5,"
                                + "\"logDate\":\"2026-10-10\",\"measurementDate\":\"2026-10-10\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(100))
                .andExpect(jsonPath("$.user.id").value(A.id()))
                .andExpect(jsonPath("$.logDate").value("2026-10-10"));
        assertEquals(80.5, records.get(20L).getWeight());
    }

    @Test
    void updateCannotChangeOwnerOrIdAndOnlyChangesEditableFields() throws Exception {
        mvc.perform(put(BASE + "/10").with(sessionUser(A)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":20,\"userId\":82,\"user\":{\"id\":82},"
                                + "\"weight\":58.5,\"logDate\":\"2026-10-11\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(10))
                .andExpect(jsonPath("$.user.id").value(A.id()))
                .andExpect(jsonPath("$.weight").value(58.5))
                .andExpect(jsonPath("$.logDate").value("2026-10-11"));
        assertSame(alice, records.get(10L).getUser());
        assertEquals(80.5, records.get(20L).getWeight());
        assertEquals(4, records.size());
    }

    @Test
    void deleteRemovesOnlyOwnedRecord() throws Exception {
        mvc.perform(delete(BASE + "/10").with(sessionUser(A)).with(csrf())).andExpect(status().isNoContent());
        assertFalse(records.containsKey(10L));
        assertTrue(records.containsKey(20L));
        assertTrue(records.containsKey(30L));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "null", "{", "{\"weight\":59.5}", "{\"logDate\":\"2026-10-10\"}",
            "{\"weight\":0,\"logDate\":\"2026-10-10\"}",
            "{\"weight\":-1,\"logDate\":\"2026-10-10\"}",
            "{\"weight\":1e309,\"logDate\":\"2026-10-10\"}",
            "{\"weight\":\"NaN\",\"logDate\":\"2026-10-10\"}",
            "{\"weight\":\"Infinity\",\"logDate\":\"2026-10-10\"}",
            "{\"weight\":59.5,\"logDate\":\"not-a-date\"}",
            "{\"weight\":59.5,\"logDate\":\"2026-02-30\"}"
    })
    void invalidCreateAndUpdateReturn400WithoutSaving(String json) throws Exception {
        for (String method : new String[] {"POST", "PUT"}) {
            String path = "POST".equals(method) ? BASE : BASE + "/10";
            mvc.perform(request(HttpMethod.valueOf(method), path).with(sessionUser(A)).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
        }
        verify(logs, never()).save(any());
        assertEquals(59.5, records.get(10L).getWeight());
        assertEquals(LocalDate.of(2026, 10, 10), records.get(10L).getLogDate());
    }

    @ParameterizedTest
    @CsvSource({"GET, ''", "GET, /10", "POST, ''", "PUT, /10", "DELETE, /10"})
    void anonymousRequestsAre401WithValidCsrf(String method, String suffix) throws Exception {
        mvc.perform(request(HttpMethod.valueOf(method), BASE + suffix).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
        verifyNoInteractions(logs, users);
    }

    @ParameterizedTest
    @CsvSource({"POST, ''", "PUT, /10", "DELETE, /10"})
    void writesWithoutValidCsrfAre403ForAnonymousAndAuthenticatedUsers(String method, String suffix)
            throws Exception {
        for (boolean authenticated : new boolean[] {false, true}) {
            for (boolean invalidToken : new boolean[] {false, true}) {
                var request = request(HttpMethod.valueOf(method), BASE + suffix)
                        .contentType(MediaType.APPLICATION_JSON).content(VALID);
                if (authenticated) request.with(sessionUser(A));
                if (invalidToken) request.with(csrf().useInvalidToken());
                mvc.perform(request).andExpect(status().isForbidden());
            }
        }
        verifyNoInteractions(logs, users);
    }

    private boolean ownedBy(BodyWeightLog record, Long ownerId) {
        return record.getUser() != null && ownerId.equals(record.getUser().getId());
    }
}
