package com.gymtracker.repository;

import com.gymtracker.model.WorkoutLog;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface WorkoutLogRepository extends JpaRepository<WorkoutLog, Long> {
    List<WorkoutLog> findByUser_Id(Long userId);
    Optional<WorkoutLog> findByIdAndUser_Id(Long id, Long userId);

    // Serialize parent changes with dependent-set inserts while checking ownership in the same query.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from WorkoutLog w where w.id = :id and w.user.id = :userId")
    Optional<WorkoutLog> findOwnedForUpdate(@Param("id") Long id, @Param("userId") Long userId);
}
