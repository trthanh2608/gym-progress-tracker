package com.gymtracker.repository;

import com.gymtracker.model.BodyWeightLog;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface BodyWeightLogRepository extends JpaRepository<BodyWeightLog, Long> {
    List<BodyWeightLog> findByUser_IdOrderByLogDateDesc(Long userId);

    @Query("select b from BodyWeightLog b where b.user.id = :userId "
            + "and (:fromDate is null or b.logDate >= :fromDate) "
            + "and (:toDate is null or b.logDate <= :toDate) "
            + "order by b.logDate desc, b.id desc")
    List<BodyWeightLog> findOwnedFiltered(
            @Param("userId") Long userId,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate,
            Pageable pageable);

    Optional<BodyWeightLog> findByIdAndUser_Id(Long id, Long userId);
}
