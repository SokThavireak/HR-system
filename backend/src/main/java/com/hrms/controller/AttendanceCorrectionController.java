package com.hrms.controller;

import com.hrms.entity.AttendanceCorrection;
import com.hrms.entity.User;
import com.hrms.repository.*;
import com.hrms.service.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Sort;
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
    private final AttendanceService attendance;

    public record Request(String employeeId, LocalDate date, LocalTime start, LocalTime end, String reason) {}

    @GetMapping("/admin/attendance/corrections")
    public List<AttendanceCorrection> history() {
        return corrections.findBySiteIdOrderByIdDesc(access.hrSite().getId());
    }

    @PostMapping("/admin/attendance/corrections")
    @Transactional
    public AttendanceCorrection request(@RequestBody Request input) {
        Long site = access.hrSite().getId();
        if (input.reason() == null || input.reason().isBlank() || input.reason().length() > 255
                || input.date() == null || input.start() == null || input.end() == null
                || !input.start().isBefore(input.end()) || input.date().atTime(input.end()).isAfter(LocalDateTime.now())) {
            throw new IllegalArgumentException("Provide a reason and a completed same-day shift");
        }
        User employee = SiteAccess.requireEmployee(users.findByEmployeeId(input.employeeId())
            .orElseThrow(() -> new IllegalArgumentException("Employee not found")), site);
        AttendanceCorrection c = new AttendanceCorrection();
        c.setSiteId(site);
        c.setUserId(employee.getId());
        c.setEmployeeId(employee.getEmployeeId());
        c.setRequesterId(access.actor().getId());
        c.setRequestedAt(Instant.now());
        c.setStatus("PENDING");
        c.setReason(input.reason().trim());
        c.setAfterIn(input.date().atTime(input.start()));
        c.setAfterOut(input.date().atTime(input.end()));
        rows.findByUserIdAndDate(employee.getId(), input.date()).ifPresent(row -> {
            if ((row.getCheckInWorksiteId() != null && !site.equals(row.getCheckInWorksiteId()))
                    || (row.getCheckOutWorksiteId() != null && !site.equals(row.getCheckOutWorksiteId()))) {
                throw new IllegalArgumentException("Original shift belongs to another site");
            }
            c.setOriginalId(row.getId());
            c.setOriginalVersion(row.getVersion());
            c.setBeforeIn(row.getClockInTime());
            c.setBeforeOut(row.getClockOutTime());
        });
        return corrections.save(c);
    }

    @GetMapping("/super-admin/corrections")
    public List<AttendanceCorrection> review() {
        return access.superViewerSite()
            .map(site -> corrections.findBySiteIdOrderByIdDesc(site.getId()))
            .orElseGet(() -> corrections.findAll(Sort.by("id").descending()));
    }

    @PostMapping("/super-admin/corrections/{id}/{decision}")
    @Transactional
    public AttendanceCorrection decide(@PathVariable Long id, @PathVariable String decision) {
        AttendanceCorrection c = corrections.findById(id).orElseThrow();
        Long actor = access.actor().getId();
        if (!"PENDING".equals(c.getStatus()) || actor.equals(c.getRequesterId()))
            throw new IllegalStateException("An independent reviewer and pending request are required");
        if ("approve".equals(decision)) {
            User user = SiteAccess.requireEmployee(users.findByIdForUpdate(c.getUserId()).orElseThrow(), c.getSiteId());
            if (!Boolean.TRUE.equals(user.getWorksite().getActive()) || !Boolean.TRUE.equals(user.getActive()))
                throw new IllegalStateException("Inactive employee or site");
            attendance.applyCorrection(user, c);
            c.setStatus("APPROVED");
        } else if ("reject".equals(decision)) {
            c.setStatus("REJECTED");
        } else throw new IllegalArgumentException("Unknown decision");
        c.setDeciderId(actor);
        c.setDecidedAt(Instant.now());
        return corrections.saveAndFlush(c);
    }
}
