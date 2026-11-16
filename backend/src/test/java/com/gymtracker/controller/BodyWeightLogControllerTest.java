package com.gymtracker.controller;

import com.gymtracker.config.SecurityConfig;
import com.gymtracker.security.LoginAuthenticationProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gymtracker.exception.BadRequestException;
import com.gymtracker.exception.GlobalExceptionHandler;
import com.gymtracker.model.BodyWeightLog;
import com.gymtracker.model.User;
import com.gymtracker.service.BodyWeightLogService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.Collections;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static com.gymtracker.security.TestSessionUsers.sessionUser;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(BodyWeightLogController.class)
@Import({GlobalExceptionHandler.class, SecurityConfig.class})
class BodyWeightLogControllerTest {

    @MockBean
    private LoginAuthenticationProvider loginAuthenticationProvider;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private BodyWeightLogService bodyWeightLogService;

    @Test
    void createBodyWeightLog_success_returnsCreated() throws Exception {
        User user = new User(1L, "john", "john@example.com", "pass");
        LocalDate date = LocalDate.of(2026, 10, 10);
        BodyWeightLog input = new BodyWeightLog(user, date, 74.5);
        BodyWeightLog saved = new BodyWeightLog(10L, user, date, 74.5);

        when(bodyWeightLogService.createBodyWeightLog(any(BodyWeightLog.class))).thenReturn(saved);

        mockMvc.perform(post("/api/body-weight-logs").with(sessionUser()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(input)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(10))
                .andExpect(jsonPath("$.weight").value(74.5))
                .andExpect(jsonPath("$.logDate").value("2026-10-10"));
    }

    @Test
    void createBodyWeightLog_invalidInput_returnsBadRequest() throws Exception {
        when(bodyWeightLogService.createBodyWeightLog(any(BodyWeightLog.class)))
                .thenThrow(new BadRequestException("Weight must be greater than 0"));

        BodyWeightLog input = new BodyWeightLog(null, LocalDate.of(2026, 10, 10), -5.0);

        mockMvc.perform(post("/api/body-weight-logs").with(sessionUser()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(input)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Weight must be greater than 0"));
    }

    @Test
    void getAllBodyWeightLogs_returnsOk() throws Exception {
        when(bodyWeightLogService.getAllBodyWeightLogs()).thenReturn(Collections.emptyList());

        mockMvc.perform(get("/api/body-weight-logs").with(sessionUser()))
                .andExpect(status().isOk());
    }

    @Test
    void getBodyWeightLogById_returnsOk() throws Exception {
        BodyWeightLog log = new BodyWeightLog(10L, null, LocalDate.now(), 70.0);
        when(bodyWeightLogService.getBodyWeightLogById(10L)).thenReturn(Optional.of(log));

        mockMvc.perform(get("/api/body-weight-logs/10").with(sessionUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(10));
    }

    @Test
    void updateBodyWeightLog_returnsOk() throws Exception {
        BodyWeightLog log = new BodyWeightLog(10L, null, LocalDate.now(), 71.0);
        when(bodyWeightLogService.updateBodyWeightLog(eq(10L), any(BodyWeightLog.class))).thenReturn(Optional.of(log));

        mockMvc.perform(put("/api/body-weight-logs/10").with(sessionUser()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(log)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(10));
    }

    @Test
    void deleteBodyWeightLog_returnsNoContent() throws Exception {
        when(bodyWeightLogService.deleteBodyWeightLog(10L)).thenReturn(true);

        mockMvc.perform(delete("/api/body-weight-logs/10").with(sessionUser()).with(csrf()))
                .andExpect(status().isNoContent());
    }
}
