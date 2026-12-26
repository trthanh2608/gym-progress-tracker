package com.gymtracker.repository;

import com.gymtracker.dto.ExerciseProgressDto;
import com.gymtracker.model.ExerciseSet;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ExerciseSetRepository extends JpaRepository<ExerciseSet, Long> {

    @Query("select new com.gymtracker.dto.ExerciseProgressDto(w.workoutDate, s.weight, s.reps) "
            + "from ExerciseSet s join s.workoutLog w "
            + "where w.exercise.id = :exerciseId and w.user.id = :userId "
            + "and (:fromDate is null or w.workoutDate >= :fromDate) "
            + "and (:toDate is null or w.workoutDate <= :toDate) "
            + "order by w.workoutDate asc, s.setNumber asc, s.id asc")
    List<ExerciseProgressDto> findProgressByExerciseIdAndUserId(
            @Param("exerciseId") Long exerciseId,
            @Param("userId") Long userId,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate,
            Pageable pageable);

    List<ExerciseSet> findByWorkoutLog_Exercise_IdAndWorkoutLog_User_IdOrderByWorkoutLog_WorkoutDateAsc(
            Long exerciseId, Long userId);

    List<ExerciseSet> findByWorkoutLog_User_Id(Long userId);
    List<ExerciseSet> findByWorkoutLog_User_IdOrderByIdDesc(Long userId, Pageable pageable);
    List<ExerciseSet> findByWorkoutLog_IdInOrderBySetNumberAscIdAsc(Collection<Long> workoutLogIds);
    Optional<ExerciseSet> findByIdAndWorkoutLog_User_Id(Long id, Long userId);
    boolean existsByWorkoutLog_Id(Long workoutLogId);
    boolean existsByWorkoutLog_IdAndSetNumber(Long workoutLogId, Integer setNumber);
    boolean existsByWorkoutLog_IdAndSetNumberAndIdNot(Long workoutLogId, Integer setNumber, Long id);

    @Query("select coalesce(max(s.setNumber), 0) from ExerciseSet s where s.workoutLog.id = :workoutLogId")
    Integer findMaxSetNumberByWorkoutLogId(@Param("workoutLogId") Long workoutLogId);

    // Fetch only the scalar parent ID so neither entity enters Hibernate's 1st-level cache before FOR UPDATE.
    @Query("select s.workoutLog.id from ExerciseSet s where s.id = :id and s.workoutLog.user.id = :userId")
    Optional<Long> findOwnedWorkoutLogId(@Param("id") Long id, @Param("userId") Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ExerciseSet s where s.id = :id and s.workoutLog.user.id = :userId")
    Optional<ExerciseSet> findOwnedForUpdate(@Param("id") Long id, @Param("userId") Long userId);
}
