package com.hrms.controller;

import com.hrms.dto.AttendanceReceiptResponse;
import com.hrms.dto.AttendanceResponse;
import com.hrms.dto.LocationAttendanceRequest;
import com.hrms.dto.WorkScheduleResponse;
import com.hrms.entity.Attendance;
import com.hrms.entity.AttendanceCorrection;
import com.hrms.entity.User;
import com.hrms.repository.AttendanceCorrectionRepository;
import com.hrms.repository.AttendanceRepository;
import com.hrms.repository.UserRepository;
import com.hrms.service.AttendanceReceiptService;
import com.hrms.service.AttendanceService;
import com.hrms.service.WorkScheduleService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/employee/attendance")
@RequiredArgsConstructor
public class EmployeeAttendanceController {

    private final AttendanceService attendanceService;
    private final AttendanceReceiptService receiptService;
    private final WorkScheduleService scheduleService;
    private final UserRepository userRepo;
    private final AttendanceRepository attendanceRepo;
    private final AttendanceCorrectionRepository correctionRepo;

    private User currentUser(UserDetails ud) {
        return userRepo.findByEmail(ud.getUsername()).orElseThrow();
    }

    @GetMapping("/status")
    public ResponseEntity<AttendanceReceiptResponse> getStatus(@AuthenticationPrincipal UserDetails ud) {
        return ResponseEntity.ok(receiptService.getReceipt(currentUser(ud)));
    }

    @GetMapping("/schedules")
    public ResponseEntity<List<WorkScheduleResponse>> getMySchedules(@AuthenticationPrincipal UserDetails ud) {
        User user = currentUser(ud);
        return ResponseEntity.ok(
            scheduleService.listForEmployee(user.getId()).stream()
                .map(WorkScheduleResponse::from)
                .collect(Collectors.toList())
        );
    }

    @PostMapping("/clock-in")
    public ResponseEntity<AttendanceResponse> clockIn(@AuthenticationPrincipal UserDetails ud,
                                                      @RequestBody(required = false) LocationAttendanceRequest req) {
        return ResponseEntity.ok(AttendanceResponse.from(
            attendanceService.clockIn(currentUser(ud).getId(), req, "WEB")));
    }

    @PostMapping("/clock-out")
    public ResponseEntity<AttendanceResponse> clockOut(@AuthenticationPrincipal UserDetails ud,
                                                       @RequestBody(required = false) LocationAttendanceRequest req) {
        return ResponseEntity.ok(AttendanceResponse.from(
            attendanceService.clockOut(currentUser(ud).getId(), req, "WEB")));
    }

    private final com.hrms.service.ShiftRules rules;

    @GetMapping("/routine")
    public Map<String, Object> routine(@AuthenticationPrincipal UserDetails ud) {
        User user = currentUser(ud);
        if (user.getWorksite() == null || user.getShiftTemplateId() == null) return Map.of();
        var t = rules.template(user, user.getWorksite());
        var day = attendanceService.currentDateFor(user);
        Map<String, Object> info = new HashMap<>();
        info.put("name", t.getName());
        info.put("start", user.getWorkStartTime());
        info.put("end", user.getWorkEndTime());
        info.put("lunchStart", t.getLunchStart());
        info.put("lunchEnd", t.getLunchEnd());
        info.put("lateGrace", t.getLateGrace());
        info.put("rate", t.rate(day));
        info.put("day", t.holiday(day) ? "Holiday" : t.working(day) ? "Working day" : "Day off");
        return info;
    }

    @GetMapping("/missing-returns")
    public List<AttendanceResponse> missing(@AuthenticationPrincipal UserDetails ud) {
        var now = attendanceService.nowInstant();
        return attendanceRepo.findByUserIdAndLunchOutIsNotNullAndReturnAtIsNull(currentUser(ud).getId())
            .stream().filter(a -> a.missingReturn(now)).map(a -> AttendanceResponse.from(a, now, null)).toList();
    }

    @GetMapping("/today")
    public ResponseEntity<?> getToday(@AuthenticationPrincipal UserDetails ud) {
        User user = currentUser(ud);
        Attendance a = attendanceService.findOpenShift(user.getId())
            .orElseGet(() -> attendanceService.findByUserAndDate(user.getId(), attendanceService.currentDateFor(user)));
        if (a != null) {
            return ResponseEntity.ok(AttendanceResponse.from(a, attendanceService.nowInstant(), null));
        }
        Map<String, Object> response = new HashMap<>();
        response.put("clockInTime", null);
        response.put("clockOutTime", null);
        response.put("worksiteAssigned", user.getWorksite() != null);
        response.put("worksiteName", user.getWorksite() != null ? user.getWorksite().getName() : null);
        response.put("message", user.getWorksite() == null
            ? "You are not assigned to a worksite yet. Please contact your Super Admin."
            : "Not clocked in today");
        return ResponseEntity.ok(response);
    }

    @GetMapping
    public ResponseEntity<List<AttendanceResponse>> getMyAttendance(
            @AuthenticationPrincipal UserDetails ud,
            @RequestParam(defaultValue = "2025-01-01") LocalDate from,
            @RequestParam(defaultValue = "2027-12-31") LocalDate to) {
        User user = currentUser(ud);
        java.time.Instant now = attendanceService.nowInstant();
        List<AttendanceCorrection> myCorrections = correctionRepo.findByUserIdOrderByIdDesc(user.getId());
        return ResponseEntity.ok(
            attendanceRepo.findByUserIdAndDateBetweenOrderByDateDesc(user.getId(), from, to)
                .stream()
                .map(row -> {
                    String corrStatus = myCorrections.stream()
                        .filter(c -> java.util.Objects.equals(c.getOriginalId(), row.getId())
                            || java.util.Objects.equals(c.getWorkday(), row.getDate()))
                        .map(AttendanceCorrection::getStatus)
                        .findFirst()
                        .orElse(null);
                    return AttendanceResponse.from(row, now, corrStatus);
                })
                .collect(Collectors.toList())
        );
    }
}
