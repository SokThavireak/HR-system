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
    @Query("select a from Attendance a where a.user.id = :userId "
        + "and (a.clockInTime is not null or a.clockOutTime is not null) "
        + "order by coalesce(a.clockOutAt, a.clockInAt) desc, coalesce(a.clockOutTime, a.clockInTime) desc, a.id desc")
    List<Attendance> latestPunch(@Param("userId") Long userId, Pageable limit);

    Optional<Attendance> findFirstByUserIdAndClockInTimeIsNotNullAndClockOutTimeIsNullOrderByClockInTimeDesc(Long userId);

    List<Attendance> findByCheckInWorksiteIdAndLunchOutIsNotNullAndReturnAtIsNull(Long site);
    List<Attendance> findByUserIdAndLunchOutIsNotNullAndReturnAtIsNull(Long user);

    List<Attendance> findByScheduleId(Long scheduleId);

    @Query("select a from Attendance a where coalesce(a.checkInWorksiteId, a.user.worksite.id) = :site "
        + "and a.clockInTime is not null and a.clockOutTime is null and a.scheduledEndAt is not null "
        + "order by a.scheduledEndAt asc, a.id asc")
    List<Attendance> findOpenScheduledAtSite(@Param("site") Long site);

    @Query("select a from Attendance a where a.clockInTime is not null and a.clockOutTime is null "
        + "and a.scheduledEndAt is not null order by a.scheduledEndAt asc, a.id asc")
    List<Attendance> findAllOpenScheduled();

    @Query("select a from Attendance a where coalesce(a.checkInWorksiteId, a.user.worksite.id) = :site "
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

    interface SiteTotals {
        Double getHours();
        Double getOvertime();
        Long getPresent();
        Long getMinutes();
        Long getLate();
    }

    @Query("""
        select coalesce(sum(a.hoursWorked),0) as hours, coalesce(sum(a.overtimeHours),0) as overtime,
          count(case when a.status = 'PRESENT' then 1 end) as present,
          coalesce(sum(case when a.status <> 'ON_LEAVE' then a.lateMinutes else 0 end),0) as minutes,
          count(case when a.status <> 'ON_LEAVE' and a.lateMinutes > 0 then 1 end) as late
        from Attendance a where coalesce(a.checkInWorksiteId,a.user.worksite.id) = :site
          and a.user.id = :userId and a.date between :start and :end
        """)
    SiteTotals siteTotals(@Param("site") Long site, @Param("userId") Long userId,
        @Param("start") LocalDate start, @Param("end") LocalDate end);

    @Query("SELECT COUNT(a) FROM Attendance a WHERE coalesce(a.checkInWorksiteId,a.user.worksite.id) = :site AND a.date BETWEEN :from AND :to AND a.status IN ('PRESENT', 'LATE')")
    long countByStatus(@Param("site") Long site, @Param("from") LocalDate from, @Param("to") LocalDate to);

    Long countByUserIdAndStatusAndDateBetween(Long userId, Attendance.AttendanceStatus status, LocalDate from, LocalDate to);

    @Query("SELECT a FROM Attendance a JOIN FETCH a.user u LEFT JOIN FETCH u.worksite "
        + "WHERE coalesce(a.checkInWorksiteId, u.worksite.id) = :site "
        + "AND a.date BETWEEN :from AND :to ORDER BY a.date DESC, a.id DESC")
    List<Attendance> findForExportBySite(@Param("site") Long site, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("SELECT a FROM Attendance a JOIN FETCH a.user u LEFT JOIN FETCH u.worksite "
        + "WHERE a.date BETWEEN :from AND :to ORDER BY a.date DESC, a.id DESC")
    List<Attendance> findForExportAll(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
