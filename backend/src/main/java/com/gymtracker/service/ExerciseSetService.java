package com.gymtracker.service;

import com.gymtracker.dto.ExerciseProgressDto;
import com.gymtracker.exception.BadRequestException;
import com.gymtracker.model.ExerciseSet;
import com.gymtracker.repository.ExerciseSetRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class ExerciseSetService {

    private final ExerciseSetRepository exerciseSetRepository;

    public ExerciseSetService(ExerciseSetRepository exerciseSetRepository) {
        this.exerciseSetRepository = exerciseSetRepository;
    }

    public List<ExerciseSet> getAllExerciseSets() {
        return exerciseSetRepository.findAll();
    }

    public Optional<ExerciseSet> getExerciseSetById(Long id) {
        return exerciseSetRepository.findById(id);
    }

    public ExerciseSet createExerciseSet(ExerciseSet exerciseSet) {
        return exerciseSetRepository.save(exerciseSet);
    }

    public Optional<ExerciseSet> updateExerciseSet(Long id, ExerciseSet updatedExerciseSet) {
        Optional<ExerciseSet> optionalExerciseSet = exerciseSetRepository.findById(id);
        if (optionalExerciseSet.isPresent()) {
            if (updatedExerciseSet == null) {
                throw new BadRequestException("Request body cannot be null");
            }
            if (updatedExerciseSet.getWeight() == null) {
                throw new BadRequestException("Weight is required");
            }
            if (!Double.isFinite(updatedExerciseSet.getWeight()) || updatedExerciseSet.getWeight() < 0) {
                throw new BadRequestException("Weight must be a finite number greater than or equal to 0");
            }
            if (updatedExerciseSet.getReps() == null) {
                throw new BadRequestException("Reps is required");
            }
            if (updatedExerciseSet.getReps() <= 0) {
                throw new BadRequestException("Reps must be greater than 0");
            }
            if (updatedExerciseSet.getSetNumber() == null) {
                throw new BadRequestException("Set number is required");
            }
            if (updatedExerciseSet.getSetNumber() <= 0) {
                throw new BadRequestException("Set number must be greater than 0");
            }

            ExerciseSet existingExerciseSet = optionalExerciseSet.get();
            // Keep the original workout even when the frontend includes workoutLog in its payload.
            existingExerciseSet.setSetNumber(updatedExerciseSet.getSetNumber());
            existingExerciseSet.setWeight(updatedExerciseSet.getWeight());
            existingExerciseSet.setReps(updatedExerciseSet.getReps());
            return Optional.of(exerciseSetRepository.save(existingExerciseSet));
        }
        return Optional.empty();
    }

    public boolean deleteExerciseSet(Long id) {
        if (exerciseSetRepository.existsById(id)) {
            exerciseSetRepository.deleteById(id);
            return true;
        }
        return false;
    }

    /**
     * Retrieve progress points for a specific exercise.
     * @param exerciseId the Exercise ID
     * @return list of DTOs ordered by workout date
     */
    public List<ExerciseProgressDto> getProgressByExerciseId(Long exerciseId) {
        List<ExerciseSet> sets = exerciseSetRepository
                .findByWorkoutLogExerciseIdOrderByWorkoutLogWorkoutDateAsc(exerciseId);
        return sets.stream()
                .map(set -> new ExerciseProgressDto(
                        set.getWorkoutLog().getWorkoutDate(),
                        set.getWeight(),
                        set.getReps()))
                .collect(Collectors.toList());
    }
}
