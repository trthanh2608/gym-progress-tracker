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

    public Optional<WorkoutLog> updateWorkoutLog(Long id, WorkoutLog updatedWorkoutLog) {
        Optional<WorkoutLog> optionalWorkoutLog = workoutLogRepository.findById(id);
        if (optionalWorkoutLog.isPresent()) {
            WorkoutLog existingWorkoutLog = optionalWorkoutLog.get();
            existingWorkoutLog.setUser(updatedWorkoutLog.getUser());
            existingWorkoutLog.setExercise(updatedWorkoutLog.getExercise());
            existingWorkoutLog.setWorkoutDate(updatedWorkoutLog.getWorkoutDate());
            return Optional.of(workoutLogRepository.save(existingWorkoutLog));
        }
        return Optional.empty();
    }

    public boolean deleteWorkoutLog(Long id) {
        if (workoutLogRepository.existsById(id)) {
            workoutLogRepository.deleteById(id);
            return true;
        }
        return false;
    }
}
