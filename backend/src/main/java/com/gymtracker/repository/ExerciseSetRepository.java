package com.gymtracker.repository;

import com.gymtracker.model.ExerciseSet;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ExerciseSetRepository extends JpaRepository<ExerciseSet, Long> {

    List<ExerciseSet> findByWorkoutLog_Exercise_IdAndWorkoutLog_User_IdOrderByWorkoutLog_WorkoutDateAsc(
            Long exerciseId, Long userId);

    List<ExerciseSet> findByWorkoutLog_User_Id(Long userId);
    Optional<ExerciseSet> findByIdAndWorkoutLog_User_Id(Long id, Long userId);
    boolean existsByWorkoutLog_Id(Long workoutLogId);
    boolean existsByWorkoutLog_IdAndSetNumber(Long workoutLogId, Integer setNumber);
    boolean existsByWorkoutLog_IdAndSetNumberAndIdNot(Long workoutLogId, Integer setNumber, Long id);

    @Query("select coalesce(max(s.setNumber), 0) from ExerciseSet s where s.workoutLog.id = :workoutLogId")
    Integer findMaxSetNumberByWorkoutLogId(@Param("workoutLogId") Long workoutLogId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ExerciseSet s where s.id = :id and s.workoutLog.user.id = :userId")
    Optional<ExerciseSet> findOwnedForUpdate(@Param("id") Long id, @Param("userId") Long userId);
}
