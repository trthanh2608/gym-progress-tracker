package com.gymtracker.controller;

import com.gymtracker.dto.WorkoutLogRequest;
import com.gymtracker.dto.WorkoutLogResponse;
import com.gymtracker.dto.WorkoutLogUpdateRequest;
import com.gymtracker.dto.WorkoutResponse;
import com.gymtracker.service.WorkoutLogService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/workout-logs")
public class WorkoutLogController {

    private final WorkoutLogService workoutLogService;

    public WorkoutLogController(WorkoutLogService workoutLogService) {
        this.workoutLogService = workoutLogService;
    }

    @GetMapping
    public List<WorkoutLogResponse> getAllWorkoutLogs(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Integer limit) {
        return workoutLogService.getAllWorkoutLogs(from, to, limit).stream()
                .map(WorkoutLogResponse::from)
                .toList();
    }

    @GetMapping("/history")
    public List<WorkoutResponse> getWorkoutHistory(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Integer limit) {
        return workoutLogService.getWorkoutHistory(from, to, limit);
    }

    @GetMapping("/{id}")
    public WorkoutLogResponse getWorkoutLogById(@PathVariable Long id) {
        return WorkoutLogResponse.from(workoutLogService.getWorkoutLogById(id));
    }

    @PostMapping
    public ResponseEntity<WorkoutResponse> createWorkoutLog(@RequestBody WorkoutLogRequest request) {
        WorkoutResponse response = workoutLogService.submitWorkout(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PutMapping("/{id}")
    public WorkoutLogResponse updateWorkoutLog(@PathVariable Long id, @RequestBody WorkoutLogUpdateRequest request) {
        return WorkoutLogResponse.from(workoutLogService.updateWorkoutLog(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteWorkoutLog(@PathVariable Long id) {
        workoutLogService.deleteWorkoutLog(id);
        return ResponseEntity.noContent().build();
    }
}
