package com.gymtracker.controller;

import com.gymtracker.dto.WorkoutLogRequest;
import com.gymtracker.dto.WorkoutLogUpdateRequest;
import com.gymtracker.dto.WorkoutResponse;
import com.gymtracker.model.WorkoutLog;
import com.gymtracker.service.WorkoutLogService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/workout-logs")
public class WorkoutLogController {

    private final WorkoutLogService workoutLogService;

    public WorkoutLogController(WorkoutLogService workoutLogService) {
        this.workoutLogService = workoutLogService;
    }

    @GetMapping
    public List<WorkoutLog> getAllWorkoutLogs() {
        return workoutLogService.getAllWorkoutLogs();
    }

    @GetMapping("/history")
    public List<WorkoutResponse> getWorkoutHistory() {
        return workoutLogService.getWorkoutHistory();
    }

    @GetMapping("/{id}")
    public WorkoutLog getWorkoutLogById(@PathVariable Long id) {
        return workoutLogService.getWorkoutLogById(id);
    }

    @PostMapping
    public ResponseEntity<WorkoutResponse> createWorkoutLog(@RequestBody WorkoutLogRequest request) {
        WorkoutResponse response = workoutLogService.submitWorkout(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PutMapping("/{id}")
    public WorkoutLog updateWorkoutLog(@PathVariable Long id, @RequestBody WorkoutLogUpdateRequest request) {
        return workoutLogService.updateWorkoutLog(id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteWorkoutLog(@PathVariable Long id) {
        workoutLogService.deleteWorkoutLog(id);
        return ResponseEntity.noContent().build();
    }
}
