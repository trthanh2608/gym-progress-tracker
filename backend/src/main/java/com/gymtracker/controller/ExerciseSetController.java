package com.gymtracker.controller;

import com.gymtracker.dto.ExerciseSetCreateRequest;
import com.gymtracker.dto.ExerciseSetUpdateRequest;
import com.gymtracker.model.ExerciseSet;
import com.gymtracker.service.ExerciseSetService;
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
@RequestMapping("/api/exercise-sets")
public class ExerciseSetController {

    private final ExerciseSetService exerciseSetService;

    public ExerciseSetController(ExerciseSetService exerciseSetService) {
        this.exerciseSetService = exerciseSetService;
    }

    @GetMapping
    public List<ExerciseSet> getAllExerciseSets() {
        return exerciseSetService.getAllExerciseSets();
    }

    @GetMapping("/{id}")
    public ExerciseSet getExerciseSetById(@PathVariable Long id) {
        return exerciseSetService.getExerciseSetById(id);
    }

    @PostMapping
    public ExerciseSet createExerciseSet(@RequestBody ExerciseSetCreateRequest request) {
        return exerciseSetService.createExerciseSet(request);
    }

    @PutMapping("/{id}")
    public ExerciseSet updateExerciseSet(@PathVariable Long id, @RequestBody ExerciseSetUpdateRequest request) {
        return exerciseSetService.updateExerciseSet(id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteExerciseSet(@PathVariable Long id) {
        exerciseSetService.deleteExerciseSet(id);
        return ResponseEntity.noContent().build();
    }
}
