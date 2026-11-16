package com.gymtracker.controller;

import com.gymtracker.dto.NutritionLogRequest;
import com.gymtracker.dto.NutritionLogResponse;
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

@RestController
@RequestMapping("/api/nutrition-logs")
public class NutritionLogController {

    private final NutritionLogService nutritionLogService;

    public NutritionLogController(NutritionLogService nutritionLogService) {
        this.nutritionLogService = nutritionLogService;
    }

    @GetMapping
    public List<NutritionLogResponse> getAllNutritionLogs() {
        return nutritionLogService.getAllNutritionLogs().stream().map(NutritionLogResponse::from).toList();
    }

    @GetMapping("/{id}")
    public NutritionLogResponse getNutritionLogById(@PathVariable Long id) {
        return NutritionLogResponse.from(nutritionLogService.getNutritionLogById(id));
    }

    @PostMapping
    public NutritionLogResponse createNutritionLog(@RequestBody NutritionLogRequest request) {
        return NutritionLogResponse.from(nutritionLogService.createNutritionLog(request));
    }

    @PutMapping("/{id}")
    public NutritionLogResponse updateNutritionLog(@PathVariable Long id, @RequestBody NutritionLogRequest request) {
        return NutritionLogResponse.from(nutritionLogService.updateNutritionLog(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteNutritionLog(@PathVariable Long id) {
        nutritionLogService.deleteNutritionLog(id);
        return ResponseEntity.noContent().build();
    }
}
