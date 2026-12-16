package com.hrms.controller;

import com.hrms.dto.AttendanceResponse;
import com.hrms.dto.LocationAttendanceRequest;
import com.hrms.entity.Attendance;
import com.hrms.entity.User;
import com.hrms.repository.AttendanceRepository;
import com.hrms.repository.UserRepository;
import com.hrms.service.AttendanceService;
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
    private final UserRepository userRepo;
    private final AttendanceRepository attendanceRepo;

    private User currentUser(UserDetails ud) {
        return userRepo.findByEmail(ud.getUsername()).orElseThrow();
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

    @GetMapping("/today")
    public ResponseEntity<?> getToday(@AuthenticationPrincipal UserDetails ud) {
        User user = currentUser(ud);
        Attendance a = attendanceService.findByUserAndDate(user.getId(), LocalDate.now());
        if (a != null) {
            return ResponseEntity.ok(AttendanceResponse.from(a));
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
        return ResponseEntity.ok(
            attendanceRepo.findByUserIdAndDateBetweenOrderByDateDesc(user.getId(), from, to)
                .stream()
                .map(AttendanceResponse::from)
                .collect(Collectors.toList())
        );
    }
}
