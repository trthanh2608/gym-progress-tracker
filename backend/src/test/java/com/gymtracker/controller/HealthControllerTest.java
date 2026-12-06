package com.gymtracker.controller;

import com.gymtracker.config.SecurityConfig;
import com.gymtracker.security.LoginAuthenticationProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = HealthController.class)
@Import(SecurityConfig.class)
class HealthControllerTest {

    @Autowired private MockMvc mvc;
    @Autowired private HealthController healthController;
    @MockBean private LoginAuthenticationProvider loginAuthenticationProvider;
    @MockBean private DataSource dataSource;

    @Test
    void livenessReturnsMinimalUpWithoutTouchingDatabase() throws Exception {
        MvcResult result = mvc.perform(get("/api/health/live"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("Permissions-Policy", SecurityConfig.PERMISSIONS_POLICY))
                .andExpect(header().string("Content-Security-Policy", SecurityConfig.API_CONTENT_SECURITY_POLICY))
                .andExpect(content().json("{\"status\":\"UP\"}", true))
                .andReturn();

        assertEquals("{\"status\":\"UP\"}", result.getResponse().getContentAsString());
        verifyNoInteractions(dataSource);
    }

    @Test
    void readinessReturns503DownDuringStartupBeforeTrafficIsAccepted() throws Exception {
        healthController.setAcceptingTraffic(false);
        try {
            mvc.perform(get("/api/health/live"))
                    .andExpect(status().isOk())
                    .andExpect(content().json("{\"status\":\"UP\"}", true));
            mvc.perform(get("/api/health/ready"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(content().json("{\"status\":\"DOWN\"}", true));
            verifyNoInteractions(dataSource);
        } finally {
            healthController.setAcceptingTraffic(true);
        }
    }

    @Test
    void readinessReturnsUpWhenDatabaseRespondsToSelectOne() throws Exception {
        Connection connection = mock(Connection.class);
        Statement statement = mock(Statement.class);
        ResultSet resultSet = mock(ResultSet.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery("SELECT 1")).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true);
        when(resultSet.getInt(1)).thenReturn(1);

        MvcResult result = mvc.perform(get("/api/health/ready"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("{\"status\":\"UP\"}", true))
                .andReturn();

        assertEquals("{\"status\":\"UP\"}", result.getResponse().getContentAsString());
        verify(statement).setQueryTimeout(2);
    }

    @Test
    void readinessReturns503DownWithoutLeakingCredentialsOrSqlErrors() throws Exception {
        when(dataSource.getConnection()).thenThrow(new SQLException(
                "Access denied for user 'secret_db_user'@'127.0.0.1' to jdbc:mysql://127.0.0.1:3306/gym_tracker"));

        MvcResult result = mvc.perform(get("/api/health/ready"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("{\"status\":\"DOWN\"}", true))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertEquals("{\"status\":\"DOWN\"}", body);
        assertFalse(body.contains("secret_db_user"));
        assertFalse(body.contains("jdbc"));
        assertFalse(body.contains("gym_tracker"));
        assertFalse(body.contains("SQLException"));
    }

    @Test
    void nonGetHealthAndActuatorEndpointsRemainDenied() throws Exception {
        mvc.perform(post("/api/health/live").with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/health/ready").with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/health/details")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/health")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
    }
}
