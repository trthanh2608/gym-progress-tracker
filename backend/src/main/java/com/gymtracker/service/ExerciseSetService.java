package com.gymtracker.service;

import com.gymtracker.dto.ExerciseProgressDto;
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
            ExerciseSet existingExerciseSet = optionalExerciseSet.get();
            existingExerciseSet.setWorkoutLog(updatedExerciseSet.getWorkoutLog());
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
