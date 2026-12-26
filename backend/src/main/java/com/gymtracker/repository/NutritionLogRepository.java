package com.gymtracker.repository;

import com.gymtracker.model.NutritionLog;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface NutritionLogRepository extends JpaRepository<NutritionLog, Long> {
    List<NutritionLog> findByUser_IdOrderByLogDateDesc(Long userId);

    @Query("select n from NutritionLog n where n.user.id = :userId "
            + "and (:fromDate is null or n.logDate >= :fromDate) "
            + "and (:toDate is null or n.logDate <= :toDate) "
            + "order by n.logDate desc, n.id desc")
    List<NutritionLog> findOwnedFiltered(
            @Param("userId") Long userId,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate,
            Pageable pageable);

    Optional<NutritionLog> findByIdAndUser_Id(Long id, Long userId);
}
