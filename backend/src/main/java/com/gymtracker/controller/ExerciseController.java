package com.gymtracker.controller;

import com.gymtracker.dto.ExerciseProgressDto;
import com.gymtracker.dto.ExerciseResponse;
import com.gymtracker.exception.ResourceNotFoundException;
import com.gymtracker.service.ExerciseService;
import com.gymtracker.service.ExerciseSetService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/exercises")
public class ExerciseController {

    private final ExerciseService exerciseService;
    private final ExerciseSetService exerciseSetService;

    public ExerciseController(ExerciseService exerciseService, ExerciseSetService exerciseSetService) {
        this.exerciseService = exerciseService;
        this.exerciseSetService = exerciseSetService;
    }

    @GetMapping
    public List<ExerciseResponse> getAllExercises() {
        return exerciseService.getAllExercises().stream()
                .map(ExerciseResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    public ExerciseResponse getExerciseById(@PathVariable Long id) {
        return exerciseService.getExerciseById(id)
                .map(ExerciseResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Exercise not found"));
    }

    @GetMapping("/{id}/progress")
    public ResponseEntity<List<ExerciseProgressDto>> getExerciseProgress(
            @PathVariable("id") Long exerciseId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Integer limit) {
        List<ExerciseProgressDto> progress = exerciseSetService.getProgressByExerciseId(exerciseId, from, to, limit);
        return ResponseEntity.ok(progress);
    }
}
