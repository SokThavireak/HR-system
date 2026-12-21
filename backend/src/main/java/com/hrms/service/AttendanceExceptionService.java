package com.hrms.service;

import com.hrms.entity.Attendance;
import com.hrms.entity.AttendanceCorrection;
import com.hrms.entity.Role.RoleName;
import com.hrms.entity.User;
import com.hrms.entity.Worksite;
import com.hrms.repository.AttendanceCorrectionRepository;
import com.hrms.repository.AttendanceRepository;
import com.hrms.repository.UserRepository;
import com.hrms.repository.WorksiteRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Computes daily worksite exceptions (overdue open shifts and corrections awaiting action)
 * with strict server-side worksite isolation on counts, lists, and detail views.
 *
 * Transfer ownership policy:
 * - Historical attendance shifts belong to their recorded checkInWorksiteId (falling back
 *   to the employee's current worksite only for legacy rows without a checkInWorksiteId).
 * - Correction cases belong to their recorded siteId (set from the shift's worksite at submission).
 * - If an employee transfers from Site A to Site B, pre-transfer shifts and correction cases
 *   remain owned by Site A (and visible to Super Admin). Site B HR cannot see or act on them.
 */
@Service
@RequiredArgsConstructor
public class AttendanceExceptionService {

    private static final List<String> ACTIONABLE_CORRECTION_STATUSES = List.of("SUBMITTED_TO_HR", "PENDING");

    private final AttendanceRepository attendanceRepo;
    private final AttendanceCorrectionRepository correctionRepo;
    private final UserRepository userRepo;
    private final WorksiteRepository worksiteRepo;
    private final SiteAccess siteAccess;
    private final Clock clock;

    public record ExceptionCounts(
        int total,
        int overdueOpenShifts,
        int pendingHrCorrections,
        int pendingSuperAdminCorrections
    ) {}

    public record ExceptionItem(
        String exceptionKey,
        String type,                 // OVERDUE_OPEN_SHIFT | CORRECTION_AWAITING_HR | CORRECTION_AWAITING_SUPER_ADMIN
        Long referenceId,
        Long userId,
        String employeeId,
        String employeeName,
        Long worksiteId,
        String worksiteName,
        LocalDate workday,
        LocalDateTime shiftStart,
        LocalDateTime shiftEnd,
        Instant scheduledEndAt,
        Instant overdueCutoffAt,
        String reason,
        String status,
        String nextResponsibleRole,
        boolean canAct,
        String actionPath
    ) {}

    public record ExceptionsView(
        Long scopedWorksiteId,
        String scopedWorksiteName,
        ExceptionCounts counts,
        List<ExceptionItem> items
    ) {}

    @Transactional(readOnly = true)
    public ExceptionsView listForAdminSite(LocalDate dateFilter) {
        Worksite site = siteAccess.attendanceSite();
        User actor = siteAccess.actor();
        boolean readOnly = SiteAccess.onlyRole(actor, RoleName.ROLE_HR_VIEWER)
            || SiteAccess.onlyRole(actor, RoleName.ROLE_SUPER_ADMIN_VIEWER);
        boolean isSuperAdmin = SiteAccess.onlyRole(actor, RoleName.ROLE_SUPER_ADMIN);
        boolean isHrAdmin = SiteAccess.onlyRole(actor, RoleName.ROLE_HR_ADMIN);

        Instant now = clock.instant();
        List<Attendance> openScheduled = attendanceRepo.findOpenScheduledAtSite(site.getId());
        List<AttendanceCorrection> pendingCorrections = correctionRepo
            .findBySiteIdAndStatusInOrderByIdDesc(site.getId(), ACTIONABLE_CORRECTION_STATUSES);

        return buildView(site.getId(), site.getName(), openScheduled, pendingCorrections,
            now, dateFilter, isHrAdmin, isSuperAdmin, readOnly);
    }

    @Transactional(readOnly = true)
    public ExceptionsView listForSuperAdmin(LocalDate dateFilter) {
        return listForAdminSite(dateFilter);
    }

    @Transactional(readOnly = true)
    public ExceptionItem getDetail(String type, Long referenceId, boolean superAdminEndpoint) {
        User actor = siteAccess.actor();
        boolean readOnly = SiteAccess.onlyRole(actor, RoleName.ROLE_HR_VIEWER)
            || SiteAccess.onlyRole(actor, RoleName.ROLE_SUPER_ADMIN_VIEWER);
        boolean isSuperAdmin = SiteAccess.onlyRole(actor, RoleName.ROLE_SUPER_ADMIN);
        boolean isHrAdmin = SiteAccess.onlyRole(actor, RoleName.ROLE_HR_ADMIN);

        Long allowedSiteId = siteAccess.attendanceSite().getId();

        String normalized = type != null ? type.trim().toUpperCase(Locale.ROOT) : "";
        if ("OVERDUE_OPEN_SHIFT".equals(normalized) || "SHIFT".equals(normalized)) {
            Attendance row = attendanceRepo.findById(referenceId)
                .orElseThrow(() -> new IllegalArgumentException("Attendance shift not found"));
            Long ownerSiteId = row.getCheckInWorksiteId() != null
                ? row.getCheckInWorksiteId()
                : (row.getUser().getWorksite() != null ? row.getUser().getWorksite().getId() : null);
            if (allowedSiteId != null && !Objects.equals(allowedSiteId, ownerSiteId)) {
                throw new AccessDeniedException("Exception record belongs to another worksite");
            }
            if (!row.isOverdueAt(clock.instant())) {
                throw new IllegalArgumentException("Shift is not currently an overdue open shift");
            }
            return mapOverdueShift(row, isHrAdmin, isSuperAdmin, readOnly);
        }

        if ("CORRECTION_AWAITING_HR".equals(normalized)
                || "CORRECTION_AWAITING_SUPER_ADMIN".equals(normalized)
                || "CORRECTION".equals(normalized)) {
            AttendanceCorrection c = correctionRepo.findById(referenceId)
                .orElseThrow(() -> new IllegalArgumentException("Correction request not found"));
            if (allowedSiteId != null && !Objects.equals(allowedSiteId, c.getSiteId())) {
                throw new AccessDeniedException("Exception record belongs to another worksite");
            }
            return mapCorrection(c, isHrAdmin, isSuperAdmin, readOnly);
        }

        throw new IllegalArgumentException("Unknown exception type: " + type);
    }

    private ExceptionsView buildView(Long siteId, String siteName,
                                     List<Attendance> openScheduled,
                                     List<AttendanceCorrection> pendingCorrections,
                                     Instant now,
                                     LocalDate dateFilter,
                                     boolean isHrAdmin,
                                     boolean isSuperAdmin,
                                     boolean readOnly) {
        List<ExceptionItem> items = new ArrayList<>();
        int overdueCount = 0;
        int hrCorrCount = 0;
        int superCorrCount = 0;

        for (Attendance row : openScheduled) {
            if (row.isOverdueAt(now) && (dateFilter == null || dateFilter.equals(row.getDate()))) {
                items.add(mapOverdueShift(row, isHrAdmin, isSuperAdmin, readOnly));
                overdueCount++;
            }
        }
        for (AttendanceCorrection c : pendingCorrections) {
            LocalDate corrWorkday = c.getWorkday() != null ? c.getWorkday()
                : (c.getAfterIn() != null ? c.getAfterIn().toLocalDate() : null);
            if (dateFilter != null && !dateFilter.equals(corrWorkday)) {
                continue;
            }
            ExceptionItem item = mapCorrection(c, isHrAdmin, isSuperAdmin, readOnly);
            items.add(item);
            if ("SUBMITTED_TO_HR".equals(c.getStatus())) {
                hrCorrCount++;
            } else if ("PENDING".equals(c.getStatus())) {
                superCorrCount++;
            }
        }

        ExceptionCounts counts = new ExceptionCounts(
            items.size(), overdueCount, hrCorrCount, superCorrCount);
        return new ExceptionsView(siteId, siteName, counts, items);
    }

    private ExceptionItem mapOverdueShift(Attendance row, boolean isHrAdmin, boolean isSuperAdmin, boolean readOnly) {
        Long siteId = row.getCheckInWorksiteId() != null
            ? row.getCheckInWorksiteId()
            : (row.getUser().getWorksite() != null ? row.getUser().getWorksite().getId() : null);
        String siteName = row.getCheckInWorksiteName() != null
            ? row.getCheckInWorksiteName()
            : (row.getUser().getWorksite() != null ? row.getUser().getWorksite().getName() : "Unknown site");
        return new ExceptionItem(
            "SHIFT-" + row.getId(),
            "OVERDUE_OPEN_SHIFT",
            row.getId(),
            readOnly ? null : row.getUser().getId(),
            readOnly ? null : row.getUser().getEmployeeId(),
            readOnly ? null : row.getUser().getFirstName() + " " + row.getUser().getLastName(),
            siteId,
            siteName,
            row.getDate(),
            readOnly ? null : row.getClockInTime(),
            null,
            readOnly ? null : row.getScheduledEndAt(),
            readOnly ? null : row.overdueCutoffAt(),
            readOnly ? null : "Scheduled shift remains open past checkout grace period",
            "OVERDUE_OPEN",
            "ROLE_HR_ADMIN",
            !readOnly && (isHrAdmin || isSuperAdmin),
            readOnly ? null : "/admin/attendance/corrections"
        );
    }

    private ExceptionItem mapCorrection(AttendanceCorrection c, boolean isHrAdmin, boolean isSuperAdmin, boolean readOnly) {
        User employee = userRepo.findById(c.getUserId()).orElse(null);
        String empName = employee != null
            ? employee.getFirstName() + " " + employee.getLastName()
            : "Employee " + c.getEmployeeId();
        String siteName = worksiteRepo.findById(c.getSiteId())
            .map(Worksite::getName)
            .orElse("Site #" + c.getSiteId());
        boolean awaitingHr = "SUBMITTED_TO_HR".equals(c.getStatus());
        String type = awaitingHr ? "CORRECTION_AWAITING_HR" : "CORRECTION_AWAITING_SUPER_ADMIN";
        String nextRole = awaitingHr ? "ROLE_HR_ADMIN" : "ROLE_SUPER_ADMIN";
        boolean canAct = !readOnly && (awaitingHr ? (isHrAdmin || isSuperAdmin) : isSuperAdmin);
        String actionPath = awaitingHr
            ? "/admin/attendance/corrections/" + c.getId() + "/review"
            : "/super-admin/corrections/" + c.getId() + "/approve";

        return new ExceptionItem(
            "CORR-" + c.getId(),
            type,
            c.getId(),
            readOnly ? null : c.getUserId(),
            readOnly ? null : c.getEmployeeId(),
            readOnly ? null : empName,
            c.getSiteId(),
            siteName,
            c.getWorkday() != null ? c.getWorkday() : (c.getAfterIn() != null ? c.getAfterIn().toLocalDate() : null),
            readOnly ? null : c.getAfterIn(),
            readOnly ? null : c.getAfterOut(),
            null,
            null,
            readOnly ? null : c.getReason(),
            c.getStatus(),
            nextRole,
            canAct,
            readOnly ? null : actionPath
        );
    }
}
