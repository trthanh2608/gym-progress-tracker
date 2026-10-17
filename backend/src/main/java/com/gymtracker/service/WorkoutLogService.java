package com.gymtracker.service;

import com.gymtracker.dto.WorkoutLogRequest;
import com.gymtracker.dto.WorkoutResponse;
import com.gymtracker.exception.BadRequestException;
import com.gymtracker.exception.ResourceNotFoundException;
import com.gymtracker.model.Exercise;
import com.gymtracker.model.ExerciseSet;
import com.gymtracker.model.User;
import com.gymtracker.model.WorkoutLog;
import com.gymtracker.repository.ExerciseRepository;
import com.gymtracker.repository.ExerciseSetRepository;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.repository.WorkoutLogRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Comparator;

@Service
public class WorkoutLogService {

    private static final Long DEFAULT_USER_ID = 1L;

    private final WorkoutLogRepository workoutLogRepository;
    private final UserRepository userRepository;
    private final ExerciseRepository exerciseRepository;
    private final ExerciseSetRepository exerciseSetRepository;

    public WorkoutLogService(WorkoutLogRepository workoutLogRepository) {
        this(workoutLogRepository, null, null, null);
    }

    @Autowired
    public WorkoutLogService(WorkoutLogRepository workoutLogRepository,
                             UserRepository userRepository,
                             ExerciseRepository exerciseRepository,
                             ExerciseSetRepository exerciseSetRepository) {
        this.workoutLogRepository = workoutLogRepository;
        this.userRepository = userRepository;
        this.exerciseRepository = exerciseRepository;
        this.exerciseSetRepository = exerciseSetRepository;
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

    @Transactional
    public WorkoutResponse submitWorkout(WorkoutLogRequest request) {
        if (request == null) {
            throw new BadRequestException("Request body cannot be null");
        }
        if (request.getExerciseId() == null) {
            throw new BadRequestException("Exercise ID is required");
        }
        if (request.getWorkoutDate() == null) {
            throw new BadRequestException("Workout date is required");
        }
        if (request.getWeight() == null) {
            throw new BadRequestException("Weight is required");
        }
        if (request.getWeight() < 0) {
            throw new BadRequestException("Weight must be greater than or equal to 0");
        }
        if (request.getReps() == null) {
            throw new BadRequestException("Reps is required");
        }
        if (request.getReps() <= 0) {
            throw new BadRequestException("Reps must be greater than 0");
        }

        Long userId = (request.getUserId() != null) ? request.getUserId() : DEFAULT_USER_ID;
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + userId));

        Exercise exercise = exerciseRepository.findById(request.getExerciseId())
                .orElseThrow(() -> new ResourceNotFoundException("Exercise not found with id: " + request.getExerciseId()));

        WorkoutLog workoutLog = new WorkoutLog(user, exercise, request.getWorkoutDate());
        WorkoutLog savedWorkoutLog = workoutLogRepository.save(workoutLog);

        ExerciseSet exerciseSet = new ExerciseSet(savedWorkoutLog, 1, request.getWeight(), request.getReps());
        ExerciseSet savedExerciseSet = exerciseSetRepository.save(exerciseSet);

        return new WorkoutResponse(savedWorkoutLog, savedExerciseSet);
    }

    @Transactional
    public WorkoutResponse createWorkout(WorkoutLogRequest request) {
        return submitWorkout(request);
    }

    public List<WorkoutResponse> getWorkoutHistory() {
        return exerciseSetRepository.findAll().stream()
                .map(set -> new WorkoutResponse(set.getWorkoutLog(), set))
                .sorted(Comparator.comparing(
                        (WorkoutResponse wr) -> wr.getWorkoutDate(),
                        Comparator.nullsLast(Comparator.naturalOrder())
                ).reversed())
                .toList();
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
