package com.gymtracker.controller;

import com.gymtracker.model.NutritionLog;
import com.gymtracker.service.NutritionLogService;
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
@RequestMapping("/api/nutrition-logs")
public class NutritionLogController {

    private final NutritionLogService nutritionLogService;

    public NutritionLogController(NutritionLogService nutritionLogService) {
        this.nutritionLogService = nutritionLogService;
    }

    @GetMapping
    public List<NutritionLog> getAllNutritionLogs() {
        return nutritionLogService.getAllNutritionLogs();
    }

    @GetMapping("/{id}")
    public Optional<NutritionLog> getNutritionLogById(@PathVariable Long id) {
        return nutritionLogService.getNutritionLogById(id);
    }

    @PostMapping
    public NutritionLog createNutritionLog(@RequestBody NutritionLog nutritionLog) {
        return nutritionLogService.createNutritionLog(nutritionLog);
    }

    @PutMapping("/{id}")
    public ResponseEntity<NutritionLog> updateNutritionLog(@PathVariable Long id, @RequestBody NutritionLog nutritionLog) {
        Optional<NutritionLog> updatedNutritionLog = nutritionLogService.updateNutritionLog(id, nutritionLog);
        if (updatedNutritionLog.isPresent()) {
            return ResponseEntity.ok(updatedNutritionLog.get());
        }
        return ResponseEntity.notFound().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteNutritionLog(@PathVariable Long id) {
        boolean deleted = nutritionLogService.deleteNutritionLog(id);
        if (deleted) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.notFound().build();
    }
}
