package com.gymtracker.service;

import com.gymtracker.dto.ExerciseProgressDto;
import com.gymtracker.dto.ExerciseSetCreateRequest;
import com.gymtracker.dto.ExerciseSetUpdateRequest;
import com.gymtracker.exception.BadRequestException;
import com.gymtracker.exception.ConflictException;
import com.gymtracker.exception.ResourceNotFoundException;
import com.gymtracker.model.ExerciseSet;
import com.gymtracker.model.WorkoutLog;
import com.gymtracker.repository.ExerciseSetRepository;
import com.gymtracker.repository.WorkoutLogRepository;
import com.gymtracker.security.SessionUser;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

@Service
public class ExerciseSetService {

    private final ExerciseSetRepository exerciseSetRepository;
    private final WorkoutLogRepository workoutLogRepository;

    public ExerciseSetService(ExerciseSetRepository exerciseSetRepository, WorkoutLogRepository workoutLogRepository) {
        this.exerciseSetRepository = exerciseSetRepository;
        this.workoutLogRepository = workoutLogRepository;
    }

    @Transactional(readOnly = true)
    public List<ExerciseSet> getAllExerciseSets() {
        return exerciseSetRepository.findByWorkoutLog_User_Id(currentUserId());
    }

    @Transactional(readOnly = true)
    public ExerciseSet getExerciseSetById(Long id) {
        return exerciseSetRepository.findByIdAndWorkoutLog_User_Id(id, currentUserId())
                .orElseThrow(this::setNotFound);
    }

    @Transactional
    public ExerciseSet createExerciseSet(ExerciseSetCreateRequest request) {
        Long userId = currentUserId();
        if (request == null) {
            throw new BadRequestException("Request body cannot be null");
        }
        Long workoutId = request.parentId();
        if (workoutId == null || workoutId <= 0) {
            throw new BadRequestException("A positive workout log ID is required");
        }
        validateWeightAndReps(request.weight(), request.reps());
        validateSetNumber(request.setNumber(), false);

        // Coordinate with workout updates and deletes that check for dependent sets under this lock.
        WorkoutLog workout = workoutLogRepository.findOwnedForUpdate(workoutId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Workout log not found"));

        int resolvedSetNumber;
        if (request.setNumber() == null) {
            Integer max = exerciseSetRepository.findMaxSetNumberByWorkoutLogId(workoutId);
            int currentMax = max == null ? 0 : max;
            if (currentMax == Integer.MAX_VALUE) {
                throw new ConflictException("Maximum set number reached for this workout");
            }
            resolvedSetNumber = currentMax + 1;
        } else {
            if (exerciseSetRepository.existsByWorkoutLog_IdAndSetNumber(workoutId, request.setNumber())) {
                throw new ConflictException("Set number already exists for this workout");
            }
            resolvedSetNumber = request.setNumber();
        }
        return exerciseSetRepository.save(new ExerciseSet(workout, resolvedSetNumber, request.weight(), request.reps()));
    }

    @Transactional
    public ExerciseSet updateExerciseSet(Long id, ExerciseSetUpdateRequest request) {
        ExerciseSet existing = findOwnedForUpdate(id);
        if (request == null) {
            throw new BadRequestException("Request body cannot be null");
        }
        validateWeightAndReps(request.weight(), request.reps());
        validateSetNumber(request.setNumber(), true);
        if (existing.getWorkoutLog() != null && existing.getWorkoutLog().getId() != null
                && !request.setNumber().equals(existing.getSetNumber())
                && exerciseSetRepository.existsByWorkoutLog_IdAndSetNumberAndIdNot(
                        existing.getWorkoutLog().getId(), request.setNumber(), existing.getId())) {
            throw new ConflictException("Set number already exists for this workout");
        }
        existing.setWeight(request.weight());
        existing.setReps(request.reps());
        existing.setSetNumber(request.setNumber());
        return exerciseSetRepository.save(existing);
    }

    @Transactional
    public void deleteExerciseSet(Long id) {
        ExerciseSet existing = findOwnedForUpdate(id);
        try {
            exerciseSetRepository.delete(existing);
            exerciseSetRepository.flush();
        } catch (DataIntegrityViolationException exception) {
            throw new ConflictException("Exercise set cannot be deleted while dependent records exist");
        }
    }

    /**
     * Retrieve the signed-in user's progress points for a specific exercise.
     * @param exerciseId the Exercise ID
     * @return list of DTOs ordered by workout date
     */
    @Transactional(readOnly = true)
    public List<ExerciseProgressDto> getProgressByExerciseId(Long exerciseId) {
        Long userId = currentUserId();
        List<ExerciseSet> sets = exerciseSetRepository
                .findByWorkoutLog_Exercise_IdAndWorkoutLog_User_IdOrderByWorkoutLog_WorkoutDateAsc(exerciseId, userId);
        return sets.stream()
                .map(set -> new ExerciseProgressDto(
                        set.getWorkoutLog().getWorkoutDate(),
                        set.getWeight(),
                        set.getReps()))
                .collect(Collectors.toList());
    }

    private ExerciseSet findOwnedForUpdate(Long id) {
        return exerciseSetRepository.findOwnedForUpdate(id, currentUserId()).orElseThrow(this::setNotFound);
    }

    private ResourceNotFoundException setNotFound() {
        return new ResourceNotFoundException("Exercise set not found");
    }

    private Long currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof SessionUser user) || user.id() == null || user.id() <= 0) {
            throw new AuthenticationCredentialsNotFoundException("Authentication required");
        }
        return user.id();
    }

    private void validateWeightAndReps(Double weight, Integer reps) {
        if (weight == null) {
            throw new BadRequestException("Weight is required");
        }
        if (!Double.isFinite(weight) || weight < 0) {
            throw new BadRequestException("Weight must be a finite number greater than or equal to 0");
        }
        if (reps == null) {
            throw new BadRequestException("Reps is required");
        }
        if (reps <= 0) {
            throw new BadRequestException("Reps must be greater than 0");
        }
    }

    private void validateSetNumber(Integer setNumber, boolean required) {
        if (setNumber == null) {
            if (required) {
                throw new BadRequestException("Set number is required");
            }
            return;
        }
        if (setNumber <= 0) {
            throw new BadRequestException("Set number must be greater than 0");
        }
    }
}
