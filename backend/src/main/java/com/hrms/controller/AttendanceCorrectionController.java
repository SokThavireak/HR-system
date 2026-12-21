package com.hrms.controller;

import com.hrms.dto.AttendanceCorrectionResponse;
import com.hrms.entity.Attendance;
import com.hrms.entity.AttendanceCorrection;
import com.hrms.entity.Role;
import com.hrms.entity.User;
import com.hrms.entity.Worksite;
import com.hrms.repository.*;
import com.hrms.service.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.time.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class AttendanceCorrectionController {

    private final SiteAccess access;
    private final AttendanceCorrectionRepository corrections;
    private final UserRepository users;
    private final AttendanceRepository rows;
    private final WorksiteRepository worksites;
    private final AttendanceService attendance;
    private final Clock clock;

    public record Request(
        String employeeId,
        LocalDate date,
        LocalTime start,
        LocalDate endDate,
        LocalTime end,
        LocalTime returnTime,
        String reason
    ) {}

    public record EmployeeRequest(
        Long attendanceId,
        LocalDate workday,
        LocalTime start,
        LocalDate endDate,
        LocalTime end,
        String reason,
        LocalTime returnTime,
        String idempotencyKey
    ) {}

    public record ReviewRequest(String action, String note) {}

    public record DecisionRequest(String note) {}

    // ── Employee self-service correction endpoints (F3) ──

    @GetMapping("/employee/attendance/corrections")
    public List<AttendanceCorrectionResponse> myCorrections(@AuthenticationPrincipal UserDetails ud) {
        User employee = users.findByEmail(ud.getUsername()).orElseThrow();
        return listEmployeeCorrections(employee.getId());
    }

    public List<AttendanceCorrectionResponse> listEmployeeCorrections(Long userId) {
        return corrections.findByUserIdOrderByIdDesc(userId)
            .stream().map(AttendanceCorrectionResponse::from).toList();
    }

    @PostMapping("/employee/attendance/corrections")
    @Transactional
    public AttendanceCorrectionResponse submitByEmployee(
            @AuthenticationPrincipal UserDetails ud,
            @RequestBody EmployeeRequest input) {
        User current = users.findByEmail(ud.getUsername()).orElseThrow();
        return submitEmployeeCorrection(current, input);
    }

    @Transactional
    public AttendanceCorrectionResponse submitEmployeeCorrection(User current, EmployeeRequest input) {
        User employee = users.findByIdForUpdate(current.getId()).orElseThrow();
        if (!Boolean.TRUE.equals(employee.getActive())
                || !SiteAccess.onlyRole(employee, Role.RoleName.ROLE_EMPLOYEE)) {
            throw new AccessDeniedException("An active employee account is required");
        }
        if (input == null || input.reason() == null || input.reason().isBlank() || input.reason().length() > 255
                || input.start() == null || input.end() == null) {
            throw new IllegalArgumentException("Provide a reason, start time, and end time");
        }

        // Resolve existing row (if reporting an incorrect punch) or missing workday
        Attendance existing = null;
        if (input.attendanceId() != null) {
            existing = rows.findById(input.attendanceId())
                .orElseThrow(() -> new IllegalArgumentException("Attendance record not found"));
            if (!Objects.equals(existing.getUser().getId(), employee.getId())) {
                throw new AccessDeniedException("You can only request corrections for your own attendance records");
            }
        } else if (input.workday() != null) {
            existing = rows.findByUserIdAndDate(employee.getId(), input.workday()).orElse(null);
        }

        LocalDate workday = existing != null ? existing.getDate() : input.workday();
        if (workday == null) {
            throw new IllegalArgumentException("Workday or attendanceId is required");
        }
        LocalDate endDate = input.endDate() != null ? input.endDate() : workday;
        LocalDateTime afterIn = workday.atTime(input.start());
        LocalDateTime afterOut = endDate.atTime(input.end());

        // Determine authoritative worksite for routing & timezone
        Long siteId = existing != null && existing.getCheckInWorksiteId() != null
            ? existing.getCheckInWorksiteId()
            : (employee.getWorksite() != null ? employee.getWorksite().getId() : null);
        if (siteId == null) {
            throw new IllegalArgumentException("No assigned worksite found to route this correction request");
        }
        Worksite site = worksites.findById(siteId).orElse(employee.getWorksite());
        ZoneId zone = site != null ? site.resolvedZoneId() : ZoneId.of("Asia/Phnom_Penh");
        LocalDateTime localNow = ZonedDateTime.ofInstant(clock.instant(), zone).toLocalDateTime();

        if (!afterOut.isAfter(afterIn) || afterOut.isAfter(localNow)) {
            throw new IllegalArgumentException("Proposed shift end must be after start and not in the future");
        }
        if (Duration.between(afterIn, afterOut).toHours() > 24) {
            throw new IllegalArgumentException("Proposed shift duration cannot exceed 24 hours");
        }

        String trimmedReason = input.reason().trim();
        String idemKey = normalizeKey(input.idempotencyKey());
        if (idemKey != null) {
            Optional<AttendanceCorrection> replay = corrections.findByUserIdAndIdempotencyKey(employee.getId(), idemKey);
            if (replay.isPresent()) {
                return AttendanceCorrectionResponse.from(replay.get());
            }
        }
        // Fallback deduplication when retrying without an explicit key
        List<AttendanceCorrection> matching = corrections.findMatchingActiveSubmission(
            employee.getId(), workday, afterIn, afterOut, trimmedReason);
        if (!matching.isEmpty()) {
            return AttendanceCorrectionResponse.from(matching.get(0));
        }

        AttendanceCorrection c = new AttendanceCorrection();
        c.setSiteId(siteId);
        c.setUserId(employee.getId());
        c.setEmployeeId(employee.getEmployeeId());
        c.setWorkday(workday);
        c.setRequesterId(employee.getId());
        c.setRequesterRole("ROLE_EMPLOYEE");
        c.setRequestedAt(clock.instant());
        c.setStatus("SUBMITTED_TO_HR");
        c.setReason(trimmedReason);
        c.setIdempotencyKey(idemKey);
        c.setAfterIn(afterIn);
        c.setAfterOut(afterOut);
        if (input.returnTime() != null) {
            LocalDateTime back = workday.atTime(input.returnTime());
            if (existing == null || existing.getLunchOut() == null
                    || !back.atZone(zone).toInstant().isAfter(existing.getLunchOut()) || !afterOut.isAfter(back))
                throw new IllegalArgumentException("Return must be between lunch checkout and final checkout");
            c.setReturnTime(back);
        } else if (existing != null && existing.awaitingReturn()) {
            throw new IllegalArgumentException("Provide the actual return from lunch");
        }
        if (existing != null) {
            c.setOriginalId(existing.getId());
            c.setOriginalVersion(existing.getVersion());
            c.setBeforeIn(existing.getClockInTime());
            c.setBeforeOut(existing.getClockOutTime());
        }
        return AttendanceCorrectionResponse.from(corrections.saveAndFlush(c));
    }

    // ── Site HR endpoints (F3 + M2) ──

    @HrRead
    @GetMapping("/admin/attendance/corrections")
    public List<AttendanceCorrectionResponse> history() {
        Long site = access.attendanceSite().getId();
        boolean masked = access.attendanceViewer();
        return corrections.findBySiteIdOrderByIdDesc(site).stream()
            .map(c -> masked ? AttendanceCorrectionResponse.builder()
                .id(c.getId()).siteId(site).workday(c.getWorkday()).status(c.getStatus())
                .stageLabel(c.stageLabel()).build() : AttendanceCorrectionResponse.from(c)).toList();
    }

    @PostMapping("/admin/attendance/corrections")
    @Transactional
    public AttendanceCorrectionResponse request(@RequestBody Request input) {
        Worksite siteObj = access.hrSite();
        Long site = siteObj.getId();
        LocalDate endDate = input.endDate() != null ? input.endDate() : input.date();
        LocalDateTime localNow = ZonedDateTime.ofInstant(clock.instant(), siteObj.resolvedZoneId()).toLocalDateTime();
        if (input.reason() == null || input.reason().isBlank() || input.reason().length() > 255
                || input.date() == null || input.start() == null || input.end() == null
                || !endDate.atTime(input.end()).isAfter(input.date().atTime(input.start()))
                || endDate.atTime(input.end()).isAfter(localNow)) {
            throw new IllegalArgumentException("Provide a reason and a completed shift");
        }
        User employee = SiteAccess.requireEmployee(users.findByEmployeeId(input.employeeId())
            .orElseThrow(() -> new IllegalArgumentException("Employee not found")), site);
        AttendanceCorrection c = new AttendanceCorrection();
        c.setSiteId(site);
        c.setUserId(employee.getId());
        c.setEmployeeId(employee.getEmployeeId());
        c.setWorkday(input.date());
        c.setRequesterId(access.actor().getId());
        c.setRequesterRole("ROLE_HR_ADMIN");
        c.setRequestedAt(clock.instant());
        c.setStatus("PENDING");
        c.setReason(input.reason().trim());
        c.setAfterIn(input.date().atTime(input.start()));
        c.setAfterOut(endDate.atTime(input.end()));
        rows.findByUserIdAndDate(employee.getId(), input.date()).ifPresent(row -> {
            if ((row.getCheckInWorksiteId() != null && !site.equals(row.getCheckInWorksiteId()))
                    || (row.getCheckOutWorksiteId() != null && !site.equals(row.getCheckOutWorksiteId()))) {
                throw new IllegalArgumentException("Original shift belongs to another site");
            }
            if (input.returnTime() != null) {
                LocalDateTime back = input.date().atTime(input.returnTime());
                if (row.getLunchOut() == null || !back.atZone(siteObj.resolvedZoneId()).toInstant().isAfter(row.getLunchOut())
                        || !c.getAfterOut().isAfter(back))
                    throw new IllegalArgumentException("Return must be between lunch checkout and final checkout");
                c.setReturnTime(back);
            } else if (row.awaitingReturn()) throw new IllegalArgumentException("Provide the actual return from lunch");
            c.setOriginalId(row.getId());
            c.setOriginalVersion(row.getVersion());
            c.setBeforeIn(row.getClockInTime());
            c.setBeforeOut(row.getClockOutTime());
        });
        return AttendanceCorrectionResponse.from(corrections.save(c));
    }

    @PostMapping("/admin/attendance/corrections/{id}/review")
    @Transactional
    public AttendanceCorrectionResponse reviewByHr(@PathVariable Long id, @RequestBody ReviewRequest input) {
        Long siteId = access.hrSite().getId();
        User actor = access.actor();
        AttendanceCorrection c = corrections.findByIdForUpdate(id)
            .orElseThrow(() -> new IllegalArgumentException("Correction request not found"));
        if (!Objects.equals(c.getSiteId(), siteId)) {
            throw new AccessDeniedException("Correction belongs to another worksite");
        }
        if (!"SUBMITTED_TO_HR".equals(c.getStatus())) {
            throw new IllegalStateException("Only corrections submitted to site HR can be reviewed here");
        }
        if (actor.getId().equals(c.getRequesterId())) {
            throw new IllegalStateException("Cannot review your own correction request");
        }
        String action = input != null && input.action() != null ? input.action().trim().toLowerCase(Locale.ROOT) : "";
        String note = input != null && StringUtils.hasText(input.note())
            ? input.note().trim().substring(0, Math.min(255, input.note().trim().length()))
            : null;
        Instant now = clock.instant();
        c.setHrReviewerId(actor.getId());
        c.setHrReviewedAt(now);
        c.setHrReviewNote(note);

        if ("forward".equals(action) || "approve".equals(action)) {
            c.setStatus("PENDING");
        } else if ("reject".equals(action)) {
            if (!StringUtils.hasText(note)) {
                throw new IllegalArgumentException("Provide a rejection explanation");
            }
            c.setStatus("REJECTED");
            c.setDeciderId(actor.getId());
            c.setDecidedAt(now);
            c.setDecisionNote(note);
        } else {
            throw new IllegalArgumentException("Review action must be 'forward' or 'reject'");
        }
        return AttendanceCorrectionResponse.from(corrections.saveAndFlush(c));
    }

    // ── Super Admin decision endpoints (F3 + M2) ──

    @GetMapping("/super-admin/corrections")
    public List<AttendanceCorrectionResponse> review() {
        return history();
    }

    @PostMapping("/super-admin/corrections/{id}/{decision}")
    @Transactional
    public AttendanceCorrectionResponse decide(
            @PathVariable Long id,
            @PathVariable String decision,
            @RequestBody(required = false) DecisionRequest body) {
        AttendanceCorrection c = corrections.findByIdForUpdate(id).orElseThrow();
        if (!access.attendanceSite().getId().equals(c.getSiteId())) {
            throw new AccessDeniedException("Correction belongs to another worksite");
        }
        Long actor = access.actor().getId();
        if (!"PENDING".equals(c.getStatus())
                || actor.equals(c.getRequesterId())
                || actor.equals(c.getHrReviewerId())) {
            throw new IllegalStateException("An independent reviewer and pending request are required");
        }
        String note = body != null && StringUtils.hasText(body.note())
            ? body.note().trim().substring(0, Math.min(255, body.note().trim().length()))
            : null;

        if ("approve".equals(decision)) {
            User user = users.findByIdForUpdate(c.getUserId()).orElseThrow();
            Worksite caseSite = worksites.findById(c.getSiteId())
                .orElseThrow(() -> new IllegalStateException("Worksite not found"));
            if (!Boolean.TRUE.equals(user.getActive()) || !Boolean.TRUE.equals(caseSite.getActive())) {
                throw new IllegalStateException("Inactive employee or site");
            }
            // If this is a missing-row correction (no original punch snapshot), require employee still assigned to this site
            if (c.getOriginalId() == null) {
                SiteAccess.requireEmployee(user, c.getSiteId());
            } else if (!SiteAccess.onlyRole(user, Role.RoleName.ROLE_EMPLOYEE)) {
                throw new AccessDeniedException("Employee account required");
            }
            attendance.applyCorrection(user, c);
            c.setStatus("APPROVED");
        } else if ("reject".equals(decision)) {
            c.setStatus("REJECTED");
        } else {
            throw new IllegalArgumentException("Unknown decision");
        }
        c.setDeciderId(actor);
        c.setDecidedAt(clock.instant());
        if (note != null) {
            c.setDecisionNote(note);
        }
        return AttendanceCorrectionResponse.from(corrections.saveAndFlush(c));
    }

    private String normalizeKey(String key) {
        if (!StringUtils.hasText(key)) return null;
        String trimmed = key.trim();
        return trimmed.length() > 128 ? trimmed.substring(0, 128) : trimmed;
    }
}
