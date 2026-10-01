package com.gymtracker.controller;

import com.gymtracker.model.BodyWeightLog;
import com.gymtracker.service.BodyWeightLogService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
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
    public BodyWeightLog createBodyWeightLog(@RequestBody BodyWeightLog bodyWeightLog) {
        return bodyWeightLogService.createBodyWeightLog(bodyWeightLog);
    }
}
