package com.gymtracker.controller;

import com.gymtracker.dto.ExerciseSetCreateRequest;
import com.gymtracker.dto.ExerciseSetResponse;
import com.gymtracker.dto.ExerciseSetUpdateRequest;
import com.gymtracker.service.ExerciseSetService;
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

import java.util.List;

@RestController
@RequestMapping("/api/exercise-sets")
public class ExerciseSetController {

    private final ExerciseSetService exerciseSetService;

    public ExerciseSetController(ExerciseSetService exerciseSetService) {
        this.exerciseSetService = exerciseSetService;
    }

    @GetMapping
    public List<ExerciseSetResponse> getAllExerciseSets(@RequestParam(required = false) Integer limit) {
        return exerciseSetService.getAllExerciseSets(limit).stream()
                .map(ExerciseSetResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    public ExerciseSetResponse getExerciseSetById(@PathVariable Long id) {
        return ExerciseSetResponse.from(exerciseSetService.getExerciseSetById(id));
    }

    @PostMapping
    public ResponseEntity<ExerciseSetResponse> createExerciseSet(@RequestBody ExerciseSetCreateRequest request) {
        ExerciseSetResponse created = ExerciseSetResponse.from(exerciseSetService.createExerciseSet(request));
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/{id}")
    public ExerciseSetResponse updateExerciseSet(@PathVariable Long id, @RequestBody ExerciseSetUpdateRequest request) {
        return ExerciseSetResponse.from(exerciseSetService.updateExerciseSet(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteExerciseSet(@PathVariable Long id) {
        exerciseSetService.deleteExerciseSet(id);
        return ResponseEntity.noContent().build();
    }
}
