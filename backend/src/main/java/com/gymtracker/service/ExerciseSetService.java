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
import com.gymtracker.security.SecurityUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
public class ExerciseSetService {

    private static final String WRITE_CONFLICT = "Exercise set conflicts with an existing record";
    private final ExerciseSetRepository exerciseSetRepository;
    private final WorkoutLogRepository workoutLogRepository;

    public ExerciseSetService(ExerciseSetRepository exerciseSetRepository, WorkoutLogRepository workoutLogRepository) {
        this.exerciseSetRepository = exerciseSetRepository;
        this.workoutLogRepository = workoutLogRepository;
    }

    @Transactional(readOnly = true)
    public List<ExerciseSet> getAllExerciseSets() {
        return getAllExerciseSets(null);
    }

    @Transactional(readOnly = true)
    public List<ExerciseSet> getAllExerciseSets(Integer limit) {
        Pageable pageable = ValidationBounds.resolveListPageable(limit);
        return exerciseSetRepository.findByWorkoutLog_User_IdOrderByIdDesc(
                SecurityUtils.requireCurrentUserId(), pageable);
    }

    @Transactional(readOnly = true)
    public ExerciseSet getExerciseSetById(Long id) {
        return exerciseSetRepository.findByIdAndWorkoutLog_User_Id(id, SecurityUtils.requireCurrentUserId())
                .orElseThrow(this::setNotFound);
    }

    @Transactional
    public ExerciseSet createExerciseSet(ExerciseSetCreateRequest request) {
        Long userId = SecurityUtils.requireCurrentUserId();
        if (request == null) {
            throw new BadRequestException("Request body cannot be null");
        }
        Long workoutId = request.parentId();
        if (workoutId == null || workoutId <= 0) {
            throw new BadRequestException("A positive workout log ID is required");
        }
        ValidationBounds.validateWorkoutWeight(request.weight());
        ValidationBounds.validateReps(request.reps());
        ValidationBounds.validateSetNumber(request.setNumber(), false);

        // Coordinate with workout updates and deletes that check for dependent sets under this lock.
        WorkoutLog workout = workoutLogRepository.findOwnedForUpdate(workoutId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Workout log not found"));

        int resolvedSetNumber;
        if (request.setNumber() == null) {
            Integer max = exerciseSetRepository.findMaxSetNumberByWorkoutLogId(workoutId);
            int currentMax = max == null ? 0 : max;
            if (currentMax >= ValidationBounds.MAX_SET_NUMBER) {
                throw new ConflictException("Maximum set number reached for this workout");
            }
            resolvedSetNumber = currentMax + 1;
        } else {
            if (exerciseSetRepository.existsByWorkoutLog_IdAndSetNumber(workoutId, request.setNumber())) {
                throw new ConflictException("Set number already exists for this workout");
            }
            resolvedSetNumber = request.setNumber();
        }
        try {
            return exerciseSetRepository.saveAndFlush(
                    new ExerciseSet(workout, resolvedSetNumber, request.weight(), request.reps()));
        } catch (DataIntegrityViolationException exception) {
            throw new ConflictException(WRITE_CONFLICT);
        }
    }

    @Transactional
    public ExerciseSet updateExerciseSet(Long id, ExerciseSetUpdateRequest request) {
        Long userId = SecurityUtils.requireCurrentUserId();
        ExerciseSet existing = lockOwnedSetWithParent(id, userId);
        if (request == null) {
            throw new BadRequestException("Request body cannot be null");
        }
        ValidationBounds.validateWorkoutWeight(request.weight());
        ValidationBounds.validateReps(request.reps());
        ValidationBounds.validateSetNumber(request.setNumber(), true);
        Long workoutId = existing.getWorkoutLog().getId();
        if (!request.setNumber().equals(existing.getSetNumber())
                && exerciseSetRepository.existsByWorkoutLog_IdAndSetNumberAndIdNot(
                        workoutId, request.setNumber(), existing.getId())) {
            throw new ConflictException("Set number already exists for this workout");
        }
        existing.setWeight(request.weight());
        existing.setReps(request.reps());
        existing.setSetNumber(request.setNumber());
        try {
            return exerciseSetRepository.saveAndFlush(existing);
        } catch (DataIntegrityViolationException exception) {
            throw new ConflictException(WRITE_CONFLICT);
        }
    }

    @Transactional
    public void deleteExerciseSet(Long id) {
        Long userId = SecurityUtils.requireCurrentUserId();
        ExerciseSet existing = lockOwnedSetWithParent(id, userId);
        try {
            exerciseSetRepository.delete(existing);
            exerciseSetRepository.flush();
        } catch (DataIntegrityViolationException exception) {
            throw new ConflictException("Exercise set cannot be deleted while dependent records exist");
        }
    }

    /**
     * Retrieve the signed-in user's progress points for a specific exercise.
     */
    @Transactional(readOnly = true)
    public List<ExerciseProgressDto> getProgressByExerciseId(Long exerciseId) {
        return getProgressByExerciseId(exerciseId, null, null, null);
    }

    @Transactional(readOnly = true)
    public List<ExerciseProgressDto> getProgressByExerciseId(
            Long exerciseId, LocalDate from, LocalDate to, Integer limit) {
        ValidationBounds.validateDateRange(from, to);
        Pageable pageable = ValidationBounds.resolveListPageable(limit);
        return exerciseSetRepository.findProgressByExerciseIdAndUserId(
                exerciseId, SecurityUtils.requireCurrentUserId(), from, to, pageable);
    }

    private ExerciseSet lockOwnedSetWithParent(Long id, Long userId) {
        // Scalar projection avoids loading ExerciseSet/WorkoutLog into Hibernate's 1st-level cache before FOR UPDATE.
        Long workoutId = exerciseSetRepository.findOwnedWorkoutLogId(id, userId)
                .orElseThrow(this::setNotFound);
        if (workoutId == null) {
            throw setNotFound();
        }
        // Acquire locks strictly Parent (WorkoutLog) -> Child (ExerciseSet) to prevent lock-inversion deadlocks.
        workoutLogRepository.findOwnedForUpdate(workoutId, userId).orElseThrow(this::setNotFound);
        ExerciseSet locked = exerciseSetRepository.findOwnedForUpdate(id, userId).orElseThrow(this::setNotFound);
        if (locked.getWorkoutLog() == null || !workoutId.equals(locked.getWorkoutLog().getId())) {
            throw setNotFound();
        }
        return locked;
    }

    private ResourceNotFoundException setNotFound() {
        return new ResourceNotFoundException("Exercise set not found");
    }
}
