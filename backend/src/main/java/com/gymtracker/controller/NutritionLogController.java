package com.gymtracker.controller;

import com.gymtracker.dto.NutritionLogRequest;
import com.gymtracker.dto.NutritionLogResponse;
import com.gymtracker.service.NutritionLogService;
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
@RequestMapping("/api/nutrition-logs")
public class NutritionLogController {

    private final NutritionLogService nutritionLogService;

    public NutritionLogController(NutritionLogService nutritionLogService) {
        this.nutritionLogService = nutritionLogService;
    }

    @GetMapping
    public List<NutritionLogResponse> getAllNutritionLogs(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Integer limit) {
        return nutritionLogService.getAllNutritionLogs(from, to, limit).stream()
                .map(NutritionLogResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    public NutritionLogResponse getNutritionLogById(@PathVariable Long id) {
        return NutritionLogResponse.from(nutritionLogService.getNutritionLogById(id));
    }

    @PostMapping
    public ResponseEntity<NutritionLogResponse> createNutritionLog(@RequestBody NutritionLogRequest request) {
        NutritionLogResponse created = NutritionLogResponse.from(nutritionLogService.createNutritionLog(request));
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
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
