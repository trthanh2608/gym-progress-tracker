package com.gymtracker.service;

import com.gymtracker.model.WorkoutLog;
import com.gymtracker.repository.WorkoutLogRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
public class WorkoutLogService {

    private final WorkoutLogRepository workoutLogRepository;

    public WorkoutLogService(WorkoutLogRepository workoutLogRepository) {
        this.workoutLogRepository = workoutLogRepository;
    }

    public List<WorkoutLog> getAllWorkoutLogs() {
        return workoutLogRepository.findAll();
    }

    public Optional<WorkoutLog> getWorkoutLogById(Long id) {
        return workoutLogRepository.findById(id);
    }

    public WorkoutLog createWorkoutLog(WorkoutLog workoutLog) {
        return workoutLogRepository.save(workoutLog);
    }
}
