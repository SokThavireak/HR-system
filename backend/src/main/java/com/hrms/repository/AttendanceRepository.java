package com.hrms.repository;

import com.hrms.entity.Attendance;
import com.hrms.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface AttendanceRepository extends JpaRepository<Attendance, Long> {
    @Query("select a from Attendance a where a.user.worksite.id = :site "
        + "and (:id is null or a.id = :id) and (:user is null or a.user.id = :user) "
        + "and a.date between :start and :end")
    Page<Attendance> atSite(@Param("site") Long site, @Param("id") Long id, @Param("user") Long user,
        @Param("start") LocalDate start, @Param("end") LocalDate end, Pageable page);

    Optional<Attendance> findByUserIdAndDate(Long userId, LocalDate date);
    boolean existsByUserIdAndDate(Long userId, LocalDate date);
    List<Attendance> findByUserIdAndDateBetweenOrderByDateDesc(Long userId, LocalDate from, LocalDate to);
    Page<Attendance> findByUserIdAndDateBetweenOrderByDateDesc(Long userId, LocalDate from, LocalDate to, Pageable pageable);

    Page<Attendance> findByDateBetween(LocalDate from, LocalDate to, Pageable pageable);
    Page<Attendance> findByUserOrderByDateDesc(User user, Pageable pageable);

    @Query("SELECT COALESCE(SUM(a.overtimeHours), 0) FROM Attendance a WHERE a.user.id = :userId AND a.date BETWEEN :from AND :to")
    Double sumOvertimeByUserAndPeriod(@Param("userId") Long userId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("SELECT COUNT(a) FROM Attendance a WHERE a.user.id = :userId AND a.status = 'PRESENT' AND a.date BETWEEN :from AND :to")
    Long countPresentDays(@Param("userId") Long userId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("SELECT COALESCE(SUM(a.hoursWorked), 0) FROM Attendance a WHERE a.user.id = :userId AND a.date BETWEEN :from AND :to")
    Double sumHoursWorked(@Param("userId") Long userId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("SELECT COALESCE(SUM(a.lateMinutes), 0) FROM Attendance a WHERE a.user.id = :userId AND a.date BETWEEN :from AND :to AND a.status <> 'ON_LEAVE'")
    Integer sumLateMinutesExcludingLeave(@Param("userId") Long userId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("SELECT COUNT(a) FROM Attendance a WHERE a.user.id = :userId AND a.date BETWEEN :from AND :to AND a.lateMinutes > 0 AND a.status <> 'ON_LEAVE'")
    Long countLateDaysExcludingLeave(@Param("userId") Long userId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("SELECT COUNT(a) FROM Attendance a WHERE a.user.worksite.id = :site AND a.date BETWEEN :from AND :to AND a.status IN ('PRESENT', 'LATE')")
    long countByStatus(@Param("site") Long site, @Param("from") LocalDate from, @Param("to") LocalDate to);

    Long countByUserIdAndStatusAndDateBetween(Long userId, Attendance.AttendanceStatus status, LocalDate from, LocalDate to);
}
