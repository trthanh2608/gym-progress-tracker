package com.gymtracker.controller;

import com.gymtracker.dto.BodyWeightLogRequest;
import com.gymtracker.dto.BodyWeightLogResponse;
import com.gymtracker.service.BodyWeightLogService;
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
@RequestMapping("/api/body-weight-logs")
public class BodyWeightLogController {

    private final BodyWeightLogService bodyWeightLogService;

    public BodyWeightLogController(BodyWeightLogService bodyWeightLogService) {
        this.bodyWeightLogService = bodyWeightLogService;
    }

    @GetMapping
    public List<BodyWeightLogResponse> getAllBodyWeightLogs(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Integer limit) {
        return bodyWeightLogService.getAllBodyWeightLogs(from, to, limit).stream()
                .map(BodyWeightLogResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    public BodyWeightLogResponse getBodyWeightLogById(@PathVariable Long id) {
        return BodyWeightLogResponse.from(bodyWeightLogService.getBodyWeightLogById(id));
    }

    @PostMapping
    public ResponseEntity<BodyWeightLogResponse> createBodyWeightLog(@RequestBody BodyWeightLogRequest request) {
        BodyWeightLogResponse created = BodyWeightLogResponse.from(bodyWeightLogService.createBodyWeightLog(request));
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/{id}")
    public BodyWeightLogResponse updateBodyWeightLog(@PathVariable Long id, @RequestBody BodyWeightLogRequest request) {
        return BodyWeightLogResponse.from(bodyWeightLogService.updateBodyWeightLog(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteBodyWeightLog(@PathVariable Long id) {
        bodyWeightLogService.deleteBodyWeightLog(id);
        return ResponseEntity.noContent().build();
    }
}
