package com.hrms.repository;

import com.hrms.entity.AttendanceCorrection;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AttendanceCorrectionRepository extends JpaRepository<AttendanceCorrection, Long> {
    List<AttendanceCorrection> findBySiteIdOrderByIdDesc(Long siteId);
    List<AttendanceCorrection> findByUserIdOrderByIdDesc(Long userId);
    Optional<AttendanceCorrection> findByUserIdAndIdempotencyKey(Long userId, String idempotencyKey);

    List<AttendanceCorrection> findBySiteIdAndStatusInOrderByIdDesc(Long siteId, Collection<String> statuses);
    List<AttendanceCorrection> findByStatusInOrderByIdDesc(Collection<String> statuses);

    @Query("select c from AttendanceCorrection c where c.userId = :userId and c.workday = :workday "
        + "and c.afterIn = :afterIn and c.afterOut = :afterOut and c.reason = :reason "
        + "and c.status in ('SUBMITTED_TO_HR', 'PENDING') order by c.id desc")
    List<AttendanceCorrection> findMatchingActiveSubmission(@Param("userId") Long userId,
                                                            @Param("workday") LocalDate workday,
                                                            @Param("afterIn") LocalDateTime afterIn,
                                                            @Param("afterOut") LocalDateTime afterOut,
                                                            @Param("reason") String reason);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from AttendanceCorrection c where c.id = :id")
    Optional<AttendanceCorrection> findByIdForUpdate(@Param("id") Long id);
}
