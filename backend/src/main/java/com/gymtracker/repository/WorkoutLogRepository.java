package com.gymtracker.repository;

import com.gymtracker.model.WorkoutLog;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface WorkoutLogRepository extends JpaRepository<WorkoutLog, Long> {
    @EntityGraph(attributePaths = "exercise")
    List<WorkoutLog> findByUser_Id(Long userId);

    @EntityGraph(attributePaths = "exercise")
    @Query("select w from WorkoutLog w where w.user.id = :userId "
            + "and (:fromDate is null or w.workoutDate >= :fromDate) "
            + "and (:toDate is null or w.workoutDate <= :toDate) "
            + "order by w.workoutDate desc, w.id desc")
    List<WorkoutLog> findOwnedFiltered(
            @Param("userId") Long userId,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate,
            Pageable pageable);

    @EntityGraph(attributePaths = "exercise")
    Optional<WorkoutLog> findByIdAndUser_Id(Long id, Long userId);

    // Serialize parent changes with dependent-set inserts while checking ownership in the same query.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from WorkoutLog w where w.id = :id and w.user.id = :userId")
    Optional<WorkoutLog> findOwnedForUpdate(@Param("id") Long id, @Param("userId") Long userId);
}
