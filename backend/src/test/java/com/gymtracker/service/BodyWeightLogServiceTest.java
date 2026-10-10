package com.gymtracker.service;

import com.gymtracker.exception.BadRequestException;
import com.gymtracker.model.BodyWeightLog;
import com.gymtracker.model.User;
import com.gymtracker.repository.BodyWeightLogRepository;
import com.gymtracker.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BodyWeightLogServiceTest {

    @Mock
    private BodyWeightLogRepository bodyWeightLogRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private BodyWeightLogService bodyWeightLogService;

    private User sampleUser;

    @BeforeEach
    void setUp() {
        sampleUser = new User(1L, "john", "john@example.com", "password");
    }

    @Test
    void createBodyWeightLog_success() {
        LocalDate date = LocalDate.of(2026, 10, 10);
        BodyWeightLog input = new BodyWeightLog(null, date, 72.5);
        BodyWeightLog saved = new BodyWeightLog(1L, sampleUser, date, 72.5);

        when(userRepository.findById(1L)).thenReturn(Optional.of(sampleUser));
        when(bodyWeightLogRepository.save(any(BodyWeightLog.class))).thenReturn(saved);

        BodyWeightLog result = bodyWeightLogService.createBodyWeightLog(input);

        assertNotNull(result);
        assertEquals(1L, result.getId());
        assertEquals(72.5, result.getWeight());
        assertEquals(date, result.getLogDate());
        verify(bodyWeightLogRepository).save(input);
    }

    @Test
    void createBodyWeightLog_nullRequest_throwsBadRequest() {
        BadRequestException ex = assertThrows(BadRequestException.class, () ->
                bodyWeightLogService.createBodyWeightLog(null));
        assertEquals("Request body cannot be null", ex.getMessage());
    }

    @Test
    void createBodyWeightLog_missingWeight_throwsBadRequest() {
        BodyWeightLog input = new BodyWeightLog(null, LocalDate.now(), null);
        BadRequestException ex = assertThrows(BadRequestException.class, () ->
                bodyWeightLogService.createBodyWeightLog(input));
        assertEquals("Weight must be greater than 0", ex.getMessage());
    }

    @Test
    void createBodyWeightLog_zeroOrNegativeWeight_throwsBadRequest() {
        BodyWeightLog input = new BodyWeightLog(null, LocalDate.now(), -2.0);
        BadRequestException ex = assertThrows(BadRequestException.class, () ->
                bodyWeightLogService.createBodyWeightLog(input));
        assertEquals("Weight must be greater than 0", ex.getMessage());
    }

    @Test
    void createBodyWeightLog_missingDate_throwsBadRequest() {
        BodyWeightLog input = new BodyWeightLog(null, null, 70.0);
        BadRequestException ex = assertThrows(BadRequestException.class, () ->
                bodyWeightLogService.createBodyWeightLog(input));
        assertEquals("Measurement date is required", ex.getMessage());
    }

    @Test
    void getAllBodyWeightLogs_returnsSorted() {
        LocalDate date1 = LocalDate.of(2026, 10, 10);
        LocalDate date2 = LocalDate.of(2026, 10, 9);
        List<BodyWeightLog> list = List.of(
                new BodyWeightLog(1L, sampleUser, date1, 75.0),
                new BodyWeightLog(2L, sampleUser, date2, 75.5)
        );

        when(bodyWeightLogRepository.findAllByOrderByLogDateDesc()).thenReturn(list);

        List<BodyWeightLog> result = bodyWeightLogService.getAllBodyWeightLogs();

        assertEquals(2, result.size());
        assertEquals(date1, result.get(0).getLogDate());
        assertEquals(date2, result.get(1).getLogDate());
    }
}
