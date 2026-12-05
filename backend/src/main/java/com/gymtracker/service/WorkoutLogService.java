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
import com.gymtracker.security.SessionUser;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Comparator;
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
        return workoutLogRepository.findByUser_Id(currentUserId());
    }

    public WorkoutLog getWorkoutLogById(Long id) {
        return workoutLogRepository.findByIdAndUser_Id(id, currentUserId())
                .orElseThrow(this::notFound);
    }

    @Transactional
    public WorkoutResponse submitWorkout(WorkoutLogRequest request) {
        Long userId = currentUserId();
        if (request == null) throw new BadRequestException("Request body cannot be null");
        validateParent(request.getExerciseId(), request.getWorkoutDate());
        if (request.getWeight() == null || !Double.isFinite(request.getWeight()) || request.getWeight() < 0) {
            throw new BadRequestException("Weight must be a finite number greater than or equal to 0");
        }
        if (request.getReps() == null || request.getReps() <= 0) {
            throw new BadRequestException("Reps must be greater than 0");
        }
        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new AuthenticationCredentialsNotFoundException("Authentication required"));
        Exercise exercise = findExercise(request.getExerciseId());
        WorkoutLog savedWorkout = workoutLogRepository.save(new WorkoutLog(owner, exercise, request.getWorkoutDate()));
        ExerciseSet savedSet = exerciseSetRepository.save(new ExerciseSet(savedWorkout, 1, request.getWeight(), request.getReps()));
        return new WorkoutResponse(savedWorkout, savedSet);
    }

    public List<WorkoutResponse> getWorkoutHistory() {
        Long userId = currentUserId();
        List<WorkoutLog> ownedWorkouts = workoutLogRepository.findByUser_Id(userId);
        List<ExerciseSet> ownedSets = exerciseSetRepository.findByWorkoutLog_User_Id(userId);

        Comparator<ExerciseSet> setOrder = Comparator
                .comparing(ExerciseSet::getSetNumber, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(ExerciseSet::getId, Comparator.nullsLast(Comparator.naturalOrder()));

        Map<Long, List<ExerciseSet>> setsByWorkoutId = ownedSets.stream()
                .filter(set -> set.getWorkoutLog() != null && set.getWorkoutLog().getId() != null)
                .sorted(setOrder)
                .collect(Collectors.groupingBy(set -> set.getWorkoutLog().getId()));

        return ownedWorkouts.stream()
                .map(workout -> new WorkoutResponse(workout, setsByWorkoutId.getOrDefault(workout.getId(), List.of())))
                .sorted(Comparator
                        .comparing(WorkoutResponse::getWorkoutDate, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(WorkoutResponse::getId, Comparator.nullsLast(Comparator.reverseOrder())))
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
        return workoutLogRepository.findOwnedForUpdate(id, currentUserId()).orElseThrow(this::notFound);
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
        if (date == null) throw new BadRequestException("Workout date is required");
    }

    private Long currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof SessionUser user) || user.id() == null) {
            throw new AuthenticationCredentialsNotFoundException("Authentication required");
        }
        return user.id();
    }
}
