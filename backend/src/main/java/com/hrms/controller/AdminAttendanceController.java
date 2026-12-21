package com.hrms.controller;

import com.hrms.dto.AttendanceResponse;
import com.hrms.entity.Attendance;
import com.hrms.entity.Attendance.AttendanceStatus;
import com.hrms.entity.User;
import com.hrms.repository.AttendanceRepository;
import com.hrms.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/v1/admin/attendance")
@PreAuthorize("hasAnyRole('HR_ADMIN', 'SUPER_ADMIN')")
@RequiredArgsConstructor
public class AdminAttendanceController {

    private final AttendanceRepository attendanceRepo;
    private final UserRepository userRepo;
    private final com.hrms.repository.LeaveRequestRepository leaveRepo;

    private final com.hrms.service.SiteAccess access;

    @HrRead
    @GetMapping
    public Page<AttendanceResponse> getAttendance(
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String employeeId,
            @RequestParam(required = false) Long id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Pageable page) {
        Long site = access.attendanceSite().getId();
        boolean masked = access.attendanceViewer();
        if (masked && (userId != null || (employeeId != null && !employeeId.isBlank()))) {
            throw new org.springframework.security.access.AccessDeniedException("Employee filters require HR access");
        }
        if (employeeId != null && !employeeId.isBlank()) {
            userId = userRepo.findByEmployeeId(employeeId).orElseThrow().getId();
        }
        if (userId != null) access.employee(userId);
        return attendanceRepo.atSite(site, id, userId, from == null ? LocalDate.of(1900, 1, 1) : from,
            to == null ? LocalDate.of(9999, 12, 31) : to, page).map(row -> masked
                ? AttendanceResponse.builder().id(row.getId()).date(row.getDate()).status(row.getStatus())
                    .checkInWorksiteId(site).build()
                : AttendanceResponse.from(row));
    }

    @HrRead
    @GetMapping("/{id}")
    public AttendanceResponse getOne(@PathVariable Long id) {
        return getAttendance(null, null, id, null, null, Pageable.unpaged()).stream().findFirst().orElseThrow();
    }

    @HrRead
    @GetMapping("/employee/{userId}")
    public Page<AttendanceResponse> getByUser(@PathVariable Long userId,
            @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to, Pageable page) {
        return getAttendance(userId, null, null, from, to, page);
    }

    @GetMapping("/export")
    public org.springframework.http.ResponseEntity<String> export(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long userId) {
        access.attendanceSite();
        StringBuilder csv = new StringBuilder("Employee,Date,Clock In,Clock Out,Hours,Status\n");
        csv.append("Export not fully implemented — use summary endpoint for data");
        return org.springframework.http.ResponseEntity.ok()
            .header("Content-Type", "text/csv")
            .header("Content-Disposition", "attachment; filename=\"attendance_" + from + "_" + to + ".csv\"")
            .body(csv.toString());
    }

    @GetMapping("/summary")
    public AttendanceSummary getSummary(
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String employeeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        Long site = access.attendanceSite().getId();
        if (from == null || to == null) {
            LocalDate now = LocalDate.now();
            from = now.withDayOfMonth(1);
            to = now.withDayOfMonth(now.lengthOfMonth());
        }
        if (userId == null && employeeId != null && !employeeId.isBlank()) {
            userId = userRepo.findByEmployeeId(employeeId).map(User::getId).orElse(null);
        }
        if (userId == null) {
            return new AttendanceSummary(0.0, 0.0, 0L, 0, 0L, 0L, 0L, 0L, 0, 0, 0, 0, 0, 0);
        }
        access.employee(userId);
        var totals = attendanceRepo.siteTotals(site, userId, from, to);

        long ilDays = leaveRepo.countByUserAndTypeAndDateRange(userId, com.hrms.entity.LeaveRequest.LeaveType.IL, from, to);
        long sickDays = leaveRepo.countByUserAndTypeAndDateRange(userId, com.hrms.entity.LeaveRequest.LeaveType.SICK, from, to);
        long specialDays = leaveRepo.countByUserAndTypeAndDateRange(userId, com.hrms.entity.LeaveRequest.LeaveType.SPECIAL, from, to);

        User user = userRepo.findById(userId).orElseThrow(() -> new RuntimeException("User not found"));

        return new AttendanceSummary(
            totals.getHours(), totals.getOvertime(), totals.getPresent(), Math.toIntExact(totals.getMinutes()), totals.getLate(),
            ilDays, sickDays, specialDays,
            user.getIlLeaveEntitlement(), (int) ilDays,
            user.getSickLeaveEntitlement(), (int) sickDays,
            user.getSpecialLeaveEntitlement(), (int) specialDays
        );
    }

    public record AttendanceSummary(
        Double totalHoursWorked,
        Double totalOvertimeHours,
        Long presentDays,
        Integer totalLateMinutes,
        Long lateDays,
        Long ilLeaveDays,
        Long sickLeaveDays,
        Long specialLeaveDays,
        Integer ilEntitlement,
        Integer ilUsed,
        Integer sickEntitlement,
        Integer sickUsed,
        Integer specialEntitlement,
        Integer specialUsed
    ) {}
}
