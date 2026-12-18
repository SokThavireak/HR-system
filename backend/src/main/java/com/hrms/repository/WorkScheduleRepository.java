package com.hrms.repository;

import com.hrms.entity.WorkSchedule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public interface WorkScheduleRepository extends JpaRepository<WorkSchedule, Long> {

    @Query("SELECT s FROM WorkSchedule s WHERE s.user.id = :userId AND s.active = true "
        + "AND (:excludeId IS NULL OR s.id <> :excludeId) "
        + "AND s.scheduledStartAt < :endAt AND s.scheduledEndAt > :startAt")
    List<WorkSchedule> findOverlapping(@Param("userId") Long userId,
                                       @Param("startAt") Instant startAt,
                                       @Param("endAt") Instant endAt,
                                       @Param("excludeId") Long excludeId);

    @Query("SELECT s FROM WorkSchedule s WHERE s.user.id = :userId AND s.active = true "
        + "AND s.scheduledStartAt <= :windowEnd AND s.scheduledEndAt >= :windowStart "
        + "ORDER BY s.scheduledStartAt ASC")
    List<WorkSchedule> findMatchingForPunch(@Param("userId") Long userId,
                                            @Param("windowStart") Instant windowStart,
                                            @Param("windowEnd") Instant windowEnd);

    List<WorkSchedule> findByWorksiteIdAndActiveTrueAndStartDateBetweenOrderByStartDateDescStartTimeAsc(
        Long worksiteId, LocalDate from, LocalDate to);

    List<WorkSchedule> findByWorksiteIdAndActiveTrueOrderByStartDateDescStartTimeAsc(Long worksiteId);

    List<WorkSchedule> findByUserIdAndActiveTrueOrderByStartDateDescStartTimeAsc(Long userId);
}
