package com.hrms.service;

import com.hrms.entity.LeaveRequest;
import com.hrms.entity.LeaveRequest.LeaveStatus;
import com.hrms.entity.LeaveRequest.LeaveType;
import com.hrms.entity.User;
import com.hrms.repository.LeaveRequestRepository;
import com.hrms.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class LeaveService {

    private final SiteAccess access;
    private final LeaveRequestRepository leaveRepo;
    private final UserRepository userRepo;

    public int getLeaveUsedThisYear(Long userId, LeaveType type) {
        LocalDate startOfYear = LocalDate.now().withDayOfYear(1);
        LocalDate endOfYear = LocalDate.now().withDayOfYear(LocalDate.now().lengthOfYear());
        return (int) leaveRepo.countByUserAndTypeAndDateRange(userId, type, startOfYear, endOfYear);
    }

    @Transactional
    public LeaveRequest requestLeave(Long userId, LeaveType type, LocalDate start, LocalDate end, String reason) {
        if (start == null || end == null) {
            throw new IllegalArgumentException("Start date and end date are required");
        }
        if (start.isAfter(end)) {
            throw new RuntimeException("Start date must be before end date");
        }
        User user = userRepo.findById(userId).orElseThrow(() -> new RuntimeException("User not found"));
        int days = (int) ChronoUnit.DAYS.between(start, end) + 1;

        validateBalance(user, type, days);

        LeaveRequest leave = LeaveRequest.builder()
            .user(user).leaveType(type).startDate(start).endDate(end)
            .totalDays(days).reason(reason).status(LeaveStatus.PENDING)
            .build();
        return leaveRepo.save(leave);
    }

    public LeaveRequest getById(Long id) {
        LeaveRequest leave = leaveRepo.findById(id).orElseThrow(() -> new RuntimeException("Leave not found"));
        SiteAccess.requireEmployee(leave.getUser(), access.hrSite().getId());
        return leave;
    }

    public List<LeaveRequest> getMyLeaves(Long userId) {
        return leaveRepo.findByUserIdOrderByCreatedAtDesc(userId);
    }

    public Page<LeaveRequest> getPending(Pageable page) {
        return leaveRepo.findByUser_WorksiteIdAndStatusOrderByCreatedAtDesc(access.hrSite().getId(), LeaveStatus.PENDING, page);
    }

    public Page<LeaveRequest> getByStatus(LeaveStatus status, Pageable page) {
        return leaveRepo.findByUser_WorksiteIdAndStatusOrderByCreatedAtDesc(access.hrSite().getId(), status, page);
    }

    @Transactional
    public LeaveRequest approve(Long leaveId, Long approverId) {
        LeaveRequest leave = leaveRepo.findByIdForUpdate(leaveId)
            .orElseThrow(() -> new RuntimeException("Leave not found"));
        if (leave.getStatus() != LeaveStatus.PENDING) {
            throw new IllegalStateException(
                "Only PENDING leave requests can be approved (current status: " + leave.getStatus() + ")");
        }

        validateBalance(leave.getUser(), leave.getLeaveType(), leave.getTotalDays());

        leave.setStatus(LeaveStatus.APPROVED);
        leave.setApprovedBy(userRepo.findById(approverId).orElseThrow(() -> new RuntimeException("User not found")));
        leave.setApprovedAt(LocalDateTime.now());
        return leaveRepo.save(leave);
    }

    @Transactional
    public LeaveRequest reject(Long leaveId, Long rejecterId, String reason) {
        LeaveRequest leave = leaveRepo.findByIdForUpdate(leaveId)
            .orElseThrow(() -> new RuntimeException("Leave not found"));
        if (leave.getStatus() != LeaveStatus.PENDING) {
            throw new IllegalStateException(
                "Only PENDING leave requests can be rejected (current status: " + leave.getStatus() + ")");
        }
        leave.setStatus(LeaveStatus.REJECTED);
        leave.setApprovedBy(userRepo.findById(rejecterId).orElseThrow(() -> new RuntimeException("User not found")));
        leave.setApprovedAt(LocalDateTime.now());
        leave.setRejectionReason(reason);
        return leaveRepo.save(leave);
    }

    /**
     * Cancels a leave request on behalf of the authenticated employee.
     * Ownership is strictly enforced and only PENDING requests may be cancelled.
     */
    @Transactional
    public LeaveRequest cancelByEmployee(Long leaveId, Long authenticatedUserId) {
        LeaveRequest leave = leaveRepo.findByIdForUpdate(leaveId)
            .orElseThrow(() -> new RuntimeException("Leave not found"));
        if (!leave.getUser().getId().equals(authenticatedUserId)) {
            throw new AccessDeniedException("You are not authorized to cancel another employee's leave request");
        }
        if (leave.getStatus() != LeaveStatus.PENDING) {
            throw new IllegalStateException(
                "Only PENDING leave requests can be cancelled (current status: " + leave.getStatus() + ")");
        }
        leave.setStatus(LeaveStatus.CANCELLED);
        return leaveRepo.save(leave);
    }

    /**
     * Cancels a leave request on behalf of an HR administrator.
     * Allowed for PENDING or APPROVED requests; rejected or already-cancelled requests conflict.
     */
    @Transactional
    public LeaveRequest cancelByAdmin(Long leaveId) {
        LeaveRequest leave = leaveRepo.findByIdForUpdate(leaveId)
            .orElseThrow(() -> new RuntimeException("Leave not found"));
        if (leave.getStatus() != LeaveStatus.PENDING && leave.getStatus() != LeaveStatus.APPROVED) {
            throw new IllegalStateException(
                "Only PENDING or APPROVED leave requests can be cancelled (current status: " + leave.getStatus() + ")");
        }
        leave.setStatus(LeaveStatus.CANCELLED);
        return leaveRepo.save(leave);
    }

    @Transactional
    public LeaveRequest cancel(Long leaveId) {
        return cancelByAdmin(leaveId);
    }

    @Transactional
    public LeaveRequest updateLeave(Long leaveId, LeaveType type, LocalDate start, LocalDate end, String reason) {
        LeaveRequest leave = leaveRepo.findByIdForUpdate(leaveId)
            .orElseThrow(() -> new RuntimeException("Leave not found"));
        if (leave.getStatus() != LeaveStatus.PENDING) {
            throw new IllegalStateException(
                "Only PENDING leave requests can be updated (current status: " + leave.getStatus() + ")");
        }
        if (start.isAfter(end)) throw new RuntimeException("Start date must be before end date");
        int days = (int) ChronoUnit.DAYS.between(start, end) + 1;
        leave.setLeaveType(type);
        leave.setStartDate(start);
        leave.setEndDate(end);
        leave.setTotalDays(days);
        leave.setReason(reason);
        return leaveRepo.save(leave);
    }

    public long countPending() { return leaveRepo.countByUser_WorksiteIdAndStatus(access.hrSite().getId(), LeaveStatus.PENDING); }
    public long countPendingByUser(Long userId) { return leaveRepo.countByUserIdAndStatus(userId, LeaveStatus.PENDING); }

    public Map<String, Object> getLeaveBalance(Long userId) {
        User user = userRepo.findById(userId).orElseThrow(() -> new RuntimeException("User not found"));
        int ilUsed = getLeaveUsedThisYear(userId, LeaveType.IL);
        int sickUsed = getLeaveUsedThisYear(userId, LeaveType.SICK);
        int specialUsed = getLeaveUsedThisYear(userId, LeaveType.SPECIAL);

        Map<String, Object> balance = new HashMap<>();
        balance.put("ilEntitlement", user.getIlLeaveEntitlement());
        balance.put("ilUsed", ilUsed);
        balance.put("ilRemaining", user.getIlLeaveEntitlement() - ilUsed);
        balance.put("sickEntitlement", user.getSickLeaveEntitlement());
        balance.put("sickUsed", sickUsed);
        balance.put("sickRemaining", user.getSickLeaveEntitlement() - sickUsed);
        balance.put("specialEntitlement", user.getSpecialLeaveEntitlement());
        balance.put("specialUsed", specialUsed);
        balance.put("specialRemaining", user.getSpecialLeaveEntitlement() - specialUsed);
        balance.put("unusedIlPaid", user.getUnusedIlPaid());
        return balance;
    }

    @Transactional
    public User updateLeaveBalance(Long userId, Integer ilEntitlement, Integer sickEntitlement, Integer specialEntitlement) {
        User user = userRepo.findById(userId).orElseThrow(() -> new RuntimeException("User not found"));
        if (ilEntitlement != null) user.setIlLeaveEntitlement(ilEntitlement);
        if (sickEntitlement != null) user.setSickLeaveEntitlement(sickEntitlement);
        if (specialEntitlement != null) user.setSpecialLeaveEntitlement(specialEntitlement);
        return userRepo.save(user);
    }

    private void validateBalance(User user, LeaveType type, int days) {
        if (type == LeaveType.IL) {
            int remaining = user.getIlLeaveEntitlement() - getLeaveUsedThisYear(user.getId(), LeaveType.IL);
            if (days > remaining)
                throw new RuntimeException("Insufficient IL balance. Remaining: " + remaining + " days");
        } else if (type == LeaveType.SICK) {
            int remaining = user.getSickLeaveEntitlement() - getLeaveUsedThisYear(user.getId(), LeaveType.SICK);
            if (days > remaining)
                throw new RuntimeException("Insufficient sick leave balance. Remaining: " + remaining + " days");
        } else if (type == LeaveType.SPECIAL) {
            int remaining = user.getSpecialLeaveEntitlement() - getLeaveUsedThisYear(user.getId(), LeaveType.SPECIAL);
            if (days > remaining)
                throw new RuntimeException("Insufficient special leave balance. Remaining: " + remaining + " days");
        }
    }
}
