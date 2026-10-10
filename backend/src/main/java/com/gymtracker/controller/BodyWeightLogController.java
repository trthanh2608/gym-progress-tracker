package com.gymtracker.controller;

import com.gymtracker.model.BodyWeightLog;
import com.gymtracker.service.BodyWeightLogService;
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
@RequestMapping("/api/body-weight-logs")
public class BodyWeightLogController {

    private final BodyWeightLogService bodyWeightLogService;

    public BodyWeightLogController(BodyWeightLogService bodyWeightLogService) {
        this.bodyWeightLogService = bodyWeightLogService;
    }

    @GetMapping
    public List<BodyWeightLog> getAllBodyWeightLogs() {
        return bodyWeightLogService.getAllBodyWeightLogs();
    }

    @GetMapping("/{id}")
    public Optional<BodyWeightLog> getBodyWeightLogById(@PathVariable Long id) {
        return bodyWeightLogService.getBodyWeightLogById(id);
    }

    @PostMapping
    public ResponseEntity<BodyWeightLog> createBodyWeightLog(@RequestBody BodyWeightLog bodyWeightLog) {
        BodyWeightLog created = bodyWeightLogService.createBodyWeightLog(bodyWeightLog);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/{id}")
    public ResponseEntity<BodyWeightLog> updateBodyWeightLog(@PathVariable Long id, @RequestBody BodyWeightLog bodyWeightLog) {
        Optional<BodyWeightLog> updatedBodyWeightLog = bodyWeightLogService.updateBodyWeightLog(id, bodyWeightLog);
        if (updatedBodyWeightLog.isPresent()) {
            return ResponseEntity.ok(updatedBodyWeightLog.get());
        }
        return ResponseEntity.notFound().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteBodyWeightLog(@PathVariable Long id) {
        boolean deleted = bodyWeightLogService.deleteBodyWeightLog(id);
        if (deleted) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.notFound().build();
    }
}
