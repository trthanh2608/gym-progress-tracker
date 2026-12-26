package com.gymtracker.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gymtracker.config.SecurityConfig;
import com.gymtracker.exception.GlobalExceptionHandler;
import com.gymtracker.model.NutritionLog;
import com.gymtracker.model.User;
import com.gymtracker.repository.NutritionLogRepository;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.security.LoginAuthenticationProvider;
import com.gymtracker.security.SessionUser;
import com.gymtracker.service.NutritionLogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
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
import java.util.stream.Stream;
import java.util.Optional;

import static com.gymtracker.security.TestSessionUsers.sessionUser;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real filters, controller, and service; mocked repositories never connect to MySQL. */
@WebMvcTest(NutritionLogController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class, NutritionLogService.class})
class NutritionLogControllerTest {

    private static final SessionUser A = new SessionUser(41L, "alice", "alice@example.com");
    private static final SessionUser B = new SessionUser(82L, "bob", "bob@example.com");
    private static final String BASE = "/api/nutrition-logs";
    private static final String VALID = "{\"logDate\":\"2026-11-16\",\"calories\":2100.5,"
            + "\"protein\":120.5,\"carbs\":250.5,\"fat\":70.5}";
    private static final String NOT_FOUND = "{\"status\":404,\"message\":\"Nutrition log not found\","
            + "\"error\":\"Nutrition log not found\"}";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @MockitoBean private LoginAuthenticationProvider loginAuthenticationProvider;
    @MockitoBean private NutritionLogRepository logs;
    @MockitoBean private UserRepository users;
    private final Map<Long, NutritionLog> records = new HashMap<>();
    private User alice;
    private User bob;
    private long nextId;

    @BeforeEach
    void setUp() {
        alice = new User(A.id(), A.username(), A.email(), "synthetic-hash-a");
        bob = new User(B.id(), B.username(), B.email(), "synthetic-hash-b");
        records.clear();
        records.put(10L, new NutritionLog(10L, alice, LocalDate.of(2026, 11, 16), 2100.5, 120.5, 250.5, 70.5));
        records.put(11L, new NutritionLog(11L, alice, LocalDate.of(2026, 11, 15), 2000.0, 110.0, 240.0, 60.0));
        records.put(20L, new NutritionLog(20L, bob, LocalDate.of(2026, 11, 16), 3000.5, 150.5, 350.5, 90.5));
        records.put(30L, new NutritionLog(30L, null, LocalDate.of(2026, 11, 16), 1800.0, 80.0, 180.0, 50.0));
        nextId = 100L;

        when(logs.findOwnedFiltered(anyLong(), isNull(), isNull(), any())).thenAnswer(invocation -> {
            Long ownerId = invocation.getArgument(0);
            return records.values().stream().filter(log -> ownedBy(log, ownerId))
                    .sorted(Comparator.comparing(NutritionLog::getLogDate).reversed()).toList();
        });
        when(logs.findByIdAndUser_Id(anyLong(), anyLong())).thenAnswer(invocation -> {
            NutritionLog log = records.get(invocation.<Long>getArgument(0));
            return Optional.ofNullable(log).filter(record -> ownedBy(record, invocation.getArgument(1)));
        });
        when(users.findById(anyLong())).thenAnswer(invocation -> {
            Long id = invocation.getArgument(0);
            return Optional.ofNullable(A.id().equals(id) ? alice : B.id().equals(id) ? bob : null);
        });
        when(logs.save(any(NutritionLog.class))).thenAnswer(invocation -> {
            NutritionLog log = invocation.getArgument(0);
            if (log.getId() == null) log.setId(nextId++);
            records.put(log.getId(), log);
            return log;
        });
        doAnswer(invocation -> {
            NutritionLog log = invocation.getArgument(0);
            records.remove(log.getId());
            return null;
        }).when(logs).delete(any(NutritionLog.class));
    }

    @Test
    void eachUserSeesOnlyTheirOwnHistoryNewestFirstWithoutPrivateUserFields() throws Exception {
        mvc.perform(get(BASE).with(sessionUser(A))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(10)).andExpect(jsonPath("$[1].id").value(11))
                .andExpect(jsonPath("$[0].logDate").value("2026-11-16"))
                .andExpect(jsonPath("$[0].user").doesNotExist())
                .andExpect(jsonPath("$[0].email").doesNotExist());
        mvc.perform(get(BASE).with(sessionUser(B))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(20));
        verify(logs).findOwnedFiltered(eq(A.id()), isNull(), isNull(), any());
        verify(logs).findOwnedFiltered(eq(B.id()), isNull(), isNull(), any());
    }

    @Test
    void userWithNoRecordsGets200AndEmptyArray() throws Exception {
        mvc.perform(get(BASE).with(sessionUser(new SessionUser(99L, "new", "new@example.com"))))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
    }

    @Test
    void ownerCanGetDecimalValuesWithOnlyFrontendResponseFields() throws Exception {
        String response = mvc.perform(get(BASE + "/10").with(sessionUser(A))).andExpect(status().isOk())
                .andExpect(content().json("{\"id\":10," + VALID.substring(1), true))
                .andReturn().getResponse().getContentAsString();
        assertFalse(response.contains(alice.getPassword()));
        assertFalse(response.contains(alice.getEmail()));
    }

    @ParameterizedTest
    @CsvSource({"GET, 20", "PUT, 20", "DELETE, 20", "GET, 30", "PUT, 30", "DELETE, 30",
            "GET, 999", "PUT, 999", "DELETE, 999"})
    void foreignOwnerlessAndMissingRecordsReturnIdentical404(String method, Long id) throws Exception {
        String before = mapper.writeValueAsString(records);
        mvc.perform(request(HttpMethod.valueOf(method), BASE + "/" + id).with(sessionUser(A)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isNotFound()).andExpect(content().json(NOT_FOUND, true));
        verify(logs).findByIdAndUser_Id(id, A.id());
        verify(logs, never()).save(any());
        verify(logs, never()).delete(any());
        assertEquals(before, mapper.writeValueAsString(records));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ",\"userId\":82", ",\"user\":{\"id\":82}",
            ",\"id\":20,\"userId\":82,\"user\":{\"id\":82,\"email\":\"spoofed@example.com\"}"})
    void createIgnoresClientIdentityAndInsertsFreshRecordOwnedBySessionUser(String extraFields) throws Exception {
        String beforeForeign = mapper.writeValueAsString(records.get(20L));
        String payload = VALID.substring(0, VALID.length() - 1) + extraFields + "}";
        mvc.perform(post(BASE).with(sessionUser(A)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isCreated())
                .andExpect(content().json("{\"id\":100," + VALID.substring(1), true));
        assertEquals(5, records.size());
        assertSame(alice, records.get(100L).getUser());
        assertEquals(beforeForeign, mapper.writeValueAsString(records.get(20L)));
        verify(users).findById(A.id());
        verify(users, never()).findById(B.id());
    }

    @Test
    void createAsSecondUserAlsoAssignsSecondUser() throws Exception {
        mvc.perform(post(BASE).with(sessionUser(B)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(100));
        assertSame(bob, records.get(100L).getUser());
    }

    @Test
    void updateChangesAllowedFieldsButCannotTransferOwnerOrRecordId() throws Exception {
        String beforeForeign = mapper.writeValueAsString(records.get(20L));
        String allowed = "{\"logDate\":\"2026-11-17\",\"calories\":2200.5,\"protein\":130.5,\"carbs\":260.5,\"fat\":80.5}";
        String payload = allowed.substring(0, allowed.length() - 1) + ",\"id\":20,\"userId\":82,\"user\":{\"id\":82}}";
        mvc.perform(put(BASE + "/10").with(sessionUser(A)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk()).andExpect(content().json("{\"id\":10," + allowed.substring(1), true));
        assertSame(alice, records.get(10L).getUser());
        assertEquals(4, records.size());
        assertEquals(beforeForeign, mapper.writeValueAsString(records.get(20L)));
    }

    @Test
    void deleteRemovesOnlyOwnedRecord() throws Exception {
        mvc.perform(delete(BASE + "/10").with(sessionUser(A)).with(csrf())).andExpect(status().isNoContent());
        assertFalse(records.containsKey(10L));
        assertTrue(records.containsKey(20L));
        assertTrue(records.containsKey(30L));
        assertSame(bob, records.get(20L).getUser());
    }

    @ParameterizedTest
    @MethodSource("invalidJsonRequests")
    void invalidOrMissingFieldsReturn400OnBothCreateAndUpdateWithoutMutatingRecords(String json) throws Exception {
        String before = mapper.writeValueAsString(records);
        for (String method : new String[] {"POST", "PUT"}) {
            String path = "POST".equals(method) ? BASE : BASE + "/10";
            mvc.perform(request(HttpMethod.valueOf(method), path).with(sessionUser(A)).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
        }
        verify(logs, never()).save(any());
        assertEquals(before, mapper.writeValueAsString(records));
    }

    static Stream<String> invalidJsonRequests() {
        Stream<String> numbers = Stream.of("calories", "protein", "carbs", "fat").flatMap(field -> {
            String token = switch (field) {
                case "calories" -> "2100.5";
                case "protein" -> "120.5";
                case "carbs" -> "250.5";
                default -> "70.5";
            };
            String property = "\"" + field + "\":" + token;
            return Stream.concat(
                    Stream.of("null", "-0.1", "1e309", "\"NaN\"", "\"Infinity\"", "\"-Infinity\"",
                                    "\"invalid\"", "true", "{}")
                            .map(value -> VALID.replace(property, "\"" + field + "\":" + value)),
                    Stream.of(VALID.replace("," + property, "")));
        });
        return Stream.concat(numbers, Stream.of("{}", "null", "[]", "{",
                VALID.replace("\"logDate\":\"2026-11-16\",", ""),
                VALID.replace("\"2026-11-16\"", "null"),
                VALID.replace("2026-11-16", "not-a-date"),
                VALID.replace("2026-11-16", "2026-02-30")));
    }

    @Test
    void zeroValuesAreAcceptedAndDateRemainsRequired() throws Exception {
        String zero = "{\"logDate\":\"2026-11-16\",\"calories\":0,\"protein\":0,\"carbs\":0,\"fat\":0}";
        mvc.perform(post(BASE).with(sessionUser(A)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(zero))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.calories").value(0.0))
                .andExpect(jsonPath("$.protein").value(0.0)).andExpect(jsonPath("$.carbs").value(0.0))
                .andExpect(jsonPath("$.fat").value(0.0));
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
    void missingAndInvalidCsrfRejectWritesForAnonymousAndAuthenticatedUsers(String method, String suffix)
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

    private boolean ownedBy(NutritionLog record, Long userId) {
        return record.getUser() != null && userId.equals(record.getUser().getId());
    }
}
