package com.hrms.repository;

import com.hrms.entity.MissedCheckoutReminder;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MissedCheckoutReminderRepository extends JpaRepository<MissedCheckoutReminder, Long> {
    Optional<MissedCheckoutReminder> findByAttendanceId(Long attendanceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from MissedCheckoutReminder r where r.attendanceId = :attendanceId")
    Optional<MissedCheckoutReminder> findByAttendanceIdForUpdate(@Param("attendanceId") Long attendanceId);

    List<MissedCheckoutReminder> findByUserIdOrderByIdDesc(Long userId);
}
