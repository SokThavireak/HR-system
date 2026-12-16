package com.hrms.controller;

import com.hrms.dto.LeaveRequestResponse;
import com.hrms.entity.LeaveRequest;
import com.hrms.entity.User;
import com.hrms.repository.UserRepository;
import com.hrms.service.ActivityLogService;
import com.hrms.service.LeaveService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/employee/leaves")
@RequiredArgsConstructor
public class EmployeeLeaveController {

    private final LeaveService leaveService;
    private final UserRepository userRepo;
    private final ActivityLogService activityLogService;

    private User currentUser(UserDetails ud) {
        return userRepo.findByEmail(ud.getUsername()).orElseThrow();
    }

    @GetMapping
    public ResponseEntity<List<LeaveRequestResponse>> getMyLeaves(@AuthenticationPrincipal UserDetails ud) {
        return ResponseEntity.ok(
            leaveService.getMyLeaves(currentUser(ud).getId()).stream()
                .map(LeaveRequestResponse::from)
                .collect(Collectors.toList()));
    }

    @PostMapping
    public ResponseEntity<LeaveRequestResponse> requestLeave(@AuthenticationPrincipal UserDetails ud,
                                                             @RequestBody LeaveRequestDto dto) {
        User u = currentUser(ud);
        LeaveRequest req = leaveService.requestLeave(
            u.getId(), dto.getLeaveType(), dto.getStartDate(), dto.getEndDate(), dto.getReason());
        activityLogService.log("New leave request from " + u.getFirstName() + " " + u.getLastName(), "LEAVE_REQUEST");
        return ResponseEntity.ok(LeaveRequestResponse.from(req));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<LeaveRequestResponse> cancelLeave(@PathVariable Long id,
                                                            @AuthenticationPrincipal UserDetails ud) {
        User u = currentUser(ud);
        LeaveRequest cancelled = leaveService.cancelByEmployee(id, u.getId());
        activityLogService.log("Leave request #" + id + " cancelled by " + u.getFirstName() + " " + u.getLastName(), "LEAVE_CANCELLED");
        return ResponseEntity.ok(LeaveRequestResponse.from(cancelled));
    }

    @lombok.Data
    public static class LeaveRequestDto {
        private LeaveRequest.LeaveType leaveType;
        private LocalDate startDate;
        private LocalDate endDate;
        private String reason;
    }
}
