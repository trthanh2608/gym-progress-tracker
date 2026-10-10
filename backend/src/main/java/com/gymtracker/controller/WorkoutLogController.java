package com.gymtracker.controller;

import com.gymtracker.dto.WorkoutLogRequest;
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
import java.util.Optional;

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
    public Optional<WorkoutLog> getWorkoutLogById(@PathVariable Long id) {
        return workoutLogService.getWorkoutLogById(id);
    }

    @PostMapping
    public ResponseEntity<WorkoutResponse> createWorkoutLog(@RequestBody WorkoutLogRequest request) {
        WorkoutResponse response = workoutLogService.submitWorkout(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PutMapping("/{id}")
    public ResponseEntity<WorkoutLog> updateWorkoutLog(@PathVariable Long id, @RequestBody WorkoutLog workoutLog) {
        Optional<WorkoutLog> updatedWorkoutLog = workoutLogService.updateWorkoutLog(id, workoutLog);
        if (updatedWorkoutLog.isPresent()) {
            return ResponseEntity.ok(updatedWorkoutLog.get());
        }
        return ResponseEntity.notFound().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteWorkoutLog(@PathVariable Long id) {
        boolean deleted = workoutLogService.deleteWorkoutLog(id);
        if (deleted) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.notFound().build();
    }
}
