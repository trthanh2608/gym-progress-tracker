package com.gymtracker.controller;

import com.gymtracker.model.Exercise;
import com.gymtracker.service.ExerciseService;
import com.gymtracker.service.ExerciseSetService;
import com.gymtracker.dto.ExerciseProgressDto;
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
@RequestMapping("/api/exercises")
public class ExerciseController {

    private final ExerciseService exerciseService;
    private final ExerciseSetService exerciseSetService;

    public ExerciseController(ExerciseService exerciseService, ExerciseSetService exerciseSetService) {
        this.exerciseService = exerciseService;
        this.exerciseSetService = exerciseSetService;
    }

    @GetMapping
    public List<Exercise> getAllExercises() {
        return exerciseService.getAllExercises();
    }

    @GetMapping("/{id}")
    public Optional<Exercise> getExerciseById(@PathVariable Long id) {
        return exerciseService.getExerciseById(id);
    }

    @PostMapping
    public Exercise createExercise(@RequestBody Exercise exercise) {
        return exerciseService.createExercise(exercise);
    }

    @PutMapping("/{id}")
    public ResponseEntity<Exercise> updateExercise(@PathVariable Long id, @RequestBody Exercise exercise) {
        Optional<Exercise> updatedExercise = exerciseService.updateExercise(id, exercise);
        if (updatedExercise.isPresent()) {
            return ResponseEntity.ok(updatedExercise.get());
        }
        return ResponseEntity.notFound().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteExercise(@PathVariable Long id) {
        boolean deleted = exerciseService.deleteExercise(id);
        if (deleted) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.notFound().build();
    }

    @GetMapping("/{id}/progress")
    public ResponseEntity<List<ExerciseProgressDto>> getExerciseProgress(@PathVariable("id") Long exerciseId) {
        List<ExerciseProgressDto> progress = exerciseSetService.getProgressByExerciseId(exerciseId);
        return ResponseEntity.ok(progress);
    }
}
