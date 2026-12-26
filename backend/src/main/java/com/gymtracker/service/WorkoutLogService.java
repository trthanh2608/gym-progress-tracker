package com.gymtracker.service;

import com.gymtracker.dto.WorkoutLogRequest;
import com.gymtracker.dto.WorkoutLogUpdateRequest;
import com.gymtracker.dto.WorkoutResponse;
import com.gymtracker.exception.BadRequestException;
import com.gymtracker.exception.ConflictException;
import com.gymtracker.exception.ResourceNotFoundException;
import com.gymtracker.model.Exercise;
import com.gymtracker.model.ExerciseSet;
import com.gymtracker.model.User;
import com.gymtracker.model.WorkoutLog;
import com.gymtracker.repository.ExerciseRepository;
import com.gymtracker.repository.ExerciseSetRepository;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.repository.WorkoutLogRepository;
import com.gymtracker.security.SecurityUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class WorkoutLogService {

    private static final String DELETE_CONFLICT = "Workout cannot be deleted while dependent records exist";
    private final WorkoutLogRepository workoutLogRepository;
    private final UserRepository userRepository;
    private final ExerciseRepository exerciseRepository;
    private final ExerciseSetRepository exerciseSetRepository;

    public WorkoutLogService(WorkoutLogRepository workoutLogRepository, UserRepository userRepository,
            ExerciseRepository exerciseRepository, ExerciseSetRepository exerciseSetRepository) {
        this.workoutLogRepository = workoutLogRepository;
        this.userRepository = userRepository;
        this.exerciseRepository = exerciseRepository;
        this.exerciseSetRepository = exerciseSetRepository;
    }

    public List<WorkoutLog> getAllWorkoutLogs() {
        return getAllWorkoutLogs(null, null, null);
    }

    public List<WorkoutLog> getAllWorkoutLogs(LocalDate from, LocalDate to, Integer limit) {
        ValidationBounds.validateDateRange(from, to);
        Pageable pageable = ValidationBounds.resolveListPageable(limit);
        return workoutLogRepository.findOwnedFiltered(SecurityUtils.requireCurrentUserId(), from, to, pageable);
    }

    public WorkoutLog getWorkoutLogById(Long id) {
        return workoutLogRepository.findByIdAndUser_Id(id, SecurityUtils.requireCurrentUserId())
                .orElseThrow(this::notFound);
    }

    @Transactional
    public WorkoutResponse submitWorkout(WorkoutLogRequest request) {
        Long userId = SecurityUtils.requireCurrentUserId();
        if (request == null) throw new BadRequestException("Request body cannot be null");
        validateParent(request.getExerciseId(), request.getWorkoutDate());
        ValidationBounds.validateWorkoutWeight(request.getWeight());
        ValidationBounds.validateReps(request.getReps());
        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new AuthenticationCredentialsNotFoundException("Authentication required"));
        Exercise exercise = findExercise(request.getExerciseId());
        WorkoutLog savedWorkout = workoutLogRepository.save(new WorkoutLog(owner, exercise, request.getWorkoutDate()));
        ExerciseSet savedSet = exerciseSetRepository.save(
                new ExerciseSet(savedWorkout, 1, request.getWeight(), request.getReps()));
        return new WorkoutResponse(savedWorkout, savedSet);
    }

    public List<WorkoutResponse> getWorkoutHistory() {
        return getWorkoutHistory(null, null, null);
    }

    public List<WorkoutResponse> getWorkoutHistory(LocalDate from, LocalDate to, Integer limit) {
        Long userId = SecurityUtils.requireCurrentUserId();
        ValidationBounds.validateDateRange(from, to);
        Pageable pageable = ValidationBounds.resolveListPageable(limit);
        List<WorkoutLog> ownedWorkouts = workoutLogRepository.findOwnedFiltered(userId, from, to, pageable);
        if (ownedWorkouts.isEmpty()) {
            return List.of();
        }
        List<Long> workoutIds = ownedWorkouts.stream()
                .map(WorkoutLog::getId)
                .filter(Objects::nonNull)
                .toList();
        Map<Long, List<ExerciseSet>> setsByWorkoutId = workoutIds.isEmpty()
                ? Map.of()
                : exerciseSetRepository.findByWorkoutLog_IdInOrderBySetNumberAscIdAsc(workoutIds).stream()
                        .filter(set -> set.getWorkoutLog() != null && set.getWorkoutLog().getId() != null)
                        .collect(Collectors.groupingBy(set -> set.getWorkoutLog().getId()));

        return ownedWorkouts.stream()
                .map(workout -> new WorkoutResponse(workout, setsByWorkoutId.getOrDefault(workout.getId(), List.of())))
                .toList();
    }

    @Transactional
    public WorkoutLog updateWorkoutLog(Long id, WorkoutLogUpdateRequest request) {
        WorkoutLog existing = findOwnedForUpdate(id);
        if (request == null) throw new BadRequestException("Request body cannot be null");
        if (request.hasOwnershipFields()) throw new BadRequestException("Workout ownership cannot be changed");
        validateParent(request.getExerciseId(), request.getWorkoutDate());
        Long previousExerciseId = existing.getExercise() == null ? null : existing.getExercise().getId();
        boolean parentChanged = !Objects.equals(previousExerciseId, request.getExerciseId())
                || !Objects.equals(existing.getWorkoutDate(), request.getWorkoutDate());
        if (parentChanged && exerciseSetRepository.existsByWorkoutLog_Id(id)) {
            throw new ConflictException("Workout exercise or date cannot be changed while exercise sets exist");
        }
        Exercise exercise = findExercise(request.getExerciseId());
        existing.setExercise(exercise);
        existing.setWorkoutDate(request.getWorkoutDate());
        return workoutLogRepository.save(existing);
    }

    @Transactional
    public void deleteWorkoutLog(Long id) {
        WorkoutLog existing = findOwnedForUpdate(id);
        if (exerciseSetRepository.existsByWorkoutLog_Id(id)) throw new ConflictException(DELETE_CONFLICT);
        try {
            workoutLogRepository.delete(existing);
            // Flush inside the transaction so a late FK constraint failure becomes a controlled JSON 409.
            workoutLogRepository.flush();
        } catch (DataIntegrityViolationException exception) {
            throw new ConflictException(DELETE_CONFLICT);
        }
    }

    private WorkoutLog findOwnedForUpdate(Long id) {
        return workoutLogRepository.findOwnedForUpdate(id, SecurityUtils.requireCurrentUserId())
                .orElseThrow(this::notFound);
    }

    private ResourceNotFoundException notFound() {
        return new ResourceNotFoundException("Workout log not found");
    }

    private Exercise findExercise(Long id) {
        return exerciseRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Exercise not found with id: " + id));
    }

    private void validateParent(Long exerciseId, LocalDate date) {
        if (exerciseId == null || exerciseId <= 0) throw new BadRequestException("A positive exercise ID is required");
        ValidationBounds.validateDate(date, "Workout date");
    }
}
