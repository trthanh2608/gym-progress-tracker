package com.gymtracker.controller;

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
import java.util.Optional;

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
    public Optional<ExerciseSet> getExerciseSetById(@PathVariable Long id) {
        return exerciseSetService.getExerciseSetById(id);
    }

    @PostMapping
    public ExerciseSet createExerciseSet(@RequestBody ExerciseSet exerciseSet) {
        return exerciseSetService.createExerciseSet(exerciseSet);
    }

    @PutMapping("/{id}")
    public ResponseEntity<ExerciseSet> updateExerciseSet(@PathVariable Long id, @RequestBody ExerciseSet exerciseSet) {
        Optional<ExerciseSet> updatedExerciseSet = exerciseSetService.updateExerciseSet(id, exerciseSet);
        if (updatedExerciseSet.isPresent()) {
            return ResponseEntity.ok(updatedExerciseSet.get());
        }
        return ResponseEntity.notFound().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteExerciseSet(@PathVariable Long id) {
        boolean deleted = exerciseSetService.deleteExerciseSet(id);
        if (deleted) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.notFound().build();
    }
}
