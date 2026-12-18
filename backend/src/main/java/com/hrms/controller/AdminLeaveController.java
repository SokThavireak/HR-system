package com.hrms.controller;

import com.hrms.dto.AdminUserResponse;
import com.hrms.dto.LeaveRequestResponse;
import com.hrms.entity.LeaveRequest;
import com.hrms.entity.LeaveRequest.LeaveStatus;
import com.hrms.repository.UserRepository;
import com.hrms.service.ActivityLogService;
import com.hrms.service.LeaveService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/admin/leaves")
@PreAuthorize("hasAnyRole('HR_ADMIN', 'SUPER_ADMIN')")
@RequiredArgsConstructor
public class AdminLeaveController {

    private final com.hrms.service.SiteAccess access;
    private final LeaveService leaveService;
    private final UserRepository userRepo;
    private final ActivityLogService activityLogService;

    @HrRead
    @GetMapping
    public Page<LeaveRequestResponse> getLeaves(@RequestParam(defaultValue = "PENDING") LeaveStatus status,
                                                @RequestParam(defaultValue = "0") int page) {
        return leaveService.getByStatus(status, PageRequest.of(page, 10))
            .map(LeaveRequestResponse::from);
    }

    @HrRead
    @GetMapping("/{id}")
    public LeaveRequestResponse getLeave(@PathVariable Long id) {
        return LeaveRequestResponse.from(leaveService.getById(id));
    }

    @PutMapping("/{id}/approve")
    public LeaveRequestResponse approve(@PathVariable Long id, @AuthenticationPrincipal UserDetails ud) {
        leaveService.getById(id);
        Long approverId = userRepo.findByEmail(ud.getUsername()).orElseThrow().getId();
        LeaveRequest req = leaveService.approve(id, approverId);
        activityLogService.log("Leave request from " + req.getUser().getFirstName() + " " + req.getUser().getLastName() + " approved", "LEAVE_APPROVED");
        return LeaveRequestResponse.from(req);
    }

    @PutMapping("/{id}/reject")
    public LeaveRequestResponse reject(@PathVariable Long id, @AuthenticationPrincipal UserDetails ud,
                                       @RequestBody RejectRequest req) {
        leaveService.getById(id);
        Long rejecterId = userRepo.findByEmail(ud.getUsername()).orElseThrow().getId();
        LeaveRequest res = leaveService.reject(id, rejecterId, req.getRejectionReason());
        activityLogService.log("Leave request from " + res.getUser().getFirstName() + " " + res.getUser().getLastName() + " rejected", "LEAVE_REJECTED");
        return LeaveRequestResponse.from(res);
    }

    @PutMapping("/{id}/cancel")
    public LeaveRequestResponse cancel(@PathVariable Long id) {
        leaveService.getById(id);
        return LeaveRequestResponse.from(leaveService.cancelByAdmin(id));
    }

    @PutMapping("/{id}")
    public LeaveRequestResponse update(@PathVariable Long id, @RequestBody UpdateRequest req) {
        leaveService.getById(id);
        return LeaveRequestResponse.from(
            leaveService.updateLeave(id, req.getLeaveType(), req.getStartDate(), req.getEndDate(), req.getReason()));
    }

    @HrRead
    @GetMapping("/balance/{userId}")
    public java.util.Map<String, Object> getLeaveBalance(@PathVariable Long userId) {
        access.employee(userId);
        return leaveService.getLeaveBalance(userId);
    }

    @PutMapping("/balance/{userId}")
    public AdminUserResponse updateLeaveBalance(@PathVariable Long userId, @RequestBody BalanceUpdateRequest req) {
        access.employee(userId);
        return AdminUserResponse.from(
            leaveService.updateLeaveBalance(userId, req.getIlLeaveEntitlement(), req.getSickLeaveEntitlement(), req.getSpecialLeaveEntitlement()));
    }

    @lombok.Data
    public static class RejectRequest {
        private String rejectionReason;
    }

    @lombok.Data
    public static class UpdateRequest {
        private LeaveRequest.LeaveType leaveType;
        private LocalDate startDate;
        private LocalDate endDate;
        private String reason;
    }

    @lombok.Data
    public static class BalanceUpdateRequest {
        private Integer ilLeaveEntitlement;
        private Integer sickLeaveEntitlement;
        private Integer specialLeaveEntitlement;
    }
}
