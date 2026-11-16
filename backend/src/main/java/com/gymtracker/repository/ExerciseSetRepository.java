package com.gymtracker.repository;

import com.gymtracker.model.ExerciseSet;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ExerciseSetRepository extends JpaRepository<ExerciseSet, Long> {

    // Retrieve ExerciseSet records for a given exercise ordered by workout date
    List<ExerciseSet> findByWorkoutLogExerciseIdOrderByWorkoutLogWorkoutDateAsc(Long exerciseId);

    // Used only by owned workout history and workout dependency checks; direct set CRUD is unchanged.
    List<ExerciseSet> findByWorkoutLog_User_Id(Long userId);
    boolean existsByWorkoutLog_Id(Long workoutLogId);

}
