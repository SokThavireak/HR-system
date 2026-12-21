package com.hrms.controller;

import com.hrms.entity.*;
import com.hrms.repository.*;
import com.hrms.service.SiteAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.time.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class OutingController {
    private final SiteAccess access;
    private final OutingRepository outings;
    private final AttendanceRepository attendance;
    private final UserRepository users;
    private final PayrollRepository payroll;
    private final Clock clock;

    public record Application(LocalDate workday, LocalTime departure, LocalTime arrival, String reason) {}
    public record Decision(String status, String note) {}
    public record Missing(String employeeId, LocalDate workday, LocalDateTime expected) {}

    @GetMapping("/admin/missing-returns")
    @Transactional(readOnly = true)
    public List<Missing> missing() {
        return attendance.findByCheckInWorksiteIdAndLunchOutIsNotNullAndReturnAtIsNull(access.hrSite().getId())
            .stream().filter(a -> a.missingReturn(clock.instant()))
            .map(a -> new Missing(a.getUser().getEmployeeId(), a.getDate(),
                LocalDateTime.ofInstant(a.getLunchDue(), ZoneId.of(a.getWorksiteTimezone())))).toList();
    }

    @GetMapping("/employee/outings")
    public List<Outing> mine() { return outings.findByUserIdOrderByIdDesc(access.actor().getId()); }

    @GetMapping("/admin/outings")
    public List<Outing> queue() { return outings.findBySiteIdOrderByIdDesc(access.hrSite().getId()); }

    @PostMapping("/employee/outings")
    @Transactional
    public Outing submit(@RequestBody Application input) {
        User employee = users.findByIdForUpdate(access.actor().getId()).orElseThrow();
        if (employee.getWorksite() == null || !Boolean.TRUE.equals(employee.getWorksite().getActive()))
            throw new AccessDeniedException("An active worksite is required");
        Long site = employee.getWorksite().getId();
        SiteAccess.requireEmployee(employee, site);
        if (input.workday() == null || input.departure() == null || input.arrival() == null
                || !input.arrival().isAfter(input.departure()) || input.reason() == null
                || input.reason().isBlank() || input.reason().length() > 255)
            throw new IllegalArgumentException("Enter a date, a same-day interval and a reason");
        for (Outing old : outings.findByUserIdAndSiteIdAndWorkday(employee.getId(), site, input.workday())) {
            if (!"REJECTED".equals(old.getStatus()) && old.getArrival().isAfter(input.departure())
                    && old.getDeparture().isBefore(input.arrival()))
                throw new IllegalStateException("This request overlaps another outing");
        }
        Outing row = new Outing();
        row.setEmployeeId(employee.getEmployeeId());
        row.setUserId(employee.getId());
        row.setSiteId(site);
        row.setWorkday(input.workday());
        row.setDeparture(input.departure());
        row.setArrival(input.arrival());
        row.setReason(input.reason().strip());
        return outings.save(row);
    }

    @PostMapping("/admin/outings/{id}/decision")
    @Transactional
    public Outing decide(@PathVariable Long id, @RequestBody Decision input) {
        Long site = access.hrSite().getId();
        Outing row = outings.findByIdAndSiteId(id, site).orElseThrow(() -> new AccessDeniedException("Unknown outing"));
        User employee = users.findByIdForUpdate(row.getUserId()).orElseThrow();
        SiteAccess.requireEmployee(employee, site);
        if (!Boolean.TRUE.equals(employee.getActive()) || employee.getId().equals(access.actor().getId()))
            throw new AccessDeniedException("Ineligible employee");
        if (!"PENDING".equals(row.getStatus())) throw new IllegalStateException("Already reviewed");
        if (input.status() == null || !Set.of("PAID","UNPAID","REJECTED").contains(input.status())
                || input.note() == null || input.note().isBlank() || input.note().length() > 255)
            throw new IllegalArgumentException("Select a decision and enter a note");
        if (payroll.existsByUserIdAndPayPeriodStartLessThanEqualAndPayPeriodEndGreaterThanEqual(
                employee.getId(), row.getWorkday(), row.getWorkday()))
            throw new IllegalStateException("Payroll already exists for this date");
        row.setStatus(input.status());
        row.setNote(input.note().strip());
        row.setReviewerId(access.actor().getId());
        row.setReviewedAt(clock.instant());
        return row;
    }
}
