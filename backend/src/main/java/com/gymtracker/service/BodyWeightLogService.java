package com.gymtracker.service;

import com.gymtracker.model.BodyWeightLog;
import com.gymtracker.repository.BodyWeightLogRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
public class BodyWeightLogService {

    private final BodyWeightLogRepository bodyWeightLogRepository;

    public BodyWeightLogService(BodyWeightLogRepository bodyWeightLogRepository) {
        this.bodyWeightLogRepository = bodyWeightLogRepository;
    }

    public List<BodyWeightLog> getAllBodyWeightLogs() {
        return bodyWeightLogRepository.findAll();
    }

    public Optional<BodyWeightLog> getBodyWeightLogById(Long id) {
        return bodyWeightLogRepository.findById(id);
    }

    public BodyWeightLog createBodyWeightLog(BodyWeightLog bodyWeightLog) {
        return bodyWeightLogRepository.save(bodyWeightLog);
    }
}
