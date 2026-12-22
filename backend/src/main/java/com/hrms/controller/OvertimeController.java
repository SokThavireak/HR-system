package com.hrms.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.entity.OvertimeRequest;
import com.hrms.entity.OvertimeRequest.Status;
import com.hrms.entity.User;
import com.hrms.repository.OvertimeRequestRepository;
import com.hrms.service.SiteAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OvertimeController {
    private static final ObjectMapper PERIOD_MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final List<Status> ACTIVE_STATUSES = List.of(Status.PENDING, Status.APPROVED);

    private final SiteAccess access;
    private final OvertimeRequestRepository requests;
    private final Clock clock;
    private final com.hrms.repository.AttendanceRepository attendance;
    private final com.hrms.repository.UserRepository users;
    private final com.hrms.repository.PayrollRepository payroll;

    public record Period(LocalTime start, LocalTime end) {}
    public record Submission(LocalDate workday, Integer minutes, String reason, List<Period> periods) {}
    public record Amendment(Integer minutes, String reason, List<Period> periods) {}
    public record Decision(Status status, String note, Long version) {}
    public record Entry(Long id, String employeeId, String name, LocalDate workday, int minutes,
                        List<Period> periods, Long previousRequestId, int revisionNumber,
                        String reason, java.math.BigDecimal multiplier, Long attendanceId, Long version,
                        Status status, Instant submittedAt, Instant reviewedAt, String decisionNote) {
        static Entry from(OvertimeRequest row) {
            User employee = row.getEmployee();
            return new Entry(row.getId(), employee.getEmployeeId(),
                employee.getFirstName() + " " + employee.getLastName(), row.getWorkday(), row.getMinutes(),
                parsePeriods(row.getPeriodsJson()), row.getPreviousRequestId(), row.getRevisionNumber(),
                row.getReason(), row.getMultiplier(), row.getAttendanceId(), row.getVersion(),
                row.getStatus(), row.getSubmittedAt(), row.getReviewedAt(), row.getDecisionNote());
        }
    }

    @GetMapping("/employee/overtime")
    public List<Entry> mine() {
        return requests.findByEmployeeIdOrderBySubmittedAtDesc(access.actor().getId())
            .stream().map(Entry::from).toList();
    }

    @PostMapping("/employee/overtime")
    @Transactional
    public Entry submit(@RequestBody Submission input) {
        User employee = users.findByIdForUpdate(access.actor().getId()).orElseThrow();
        if (employee.getWorksite() == null || !Boolean.TRUE.equals(employee.getWorksite().getActive())) {
            throw new AccessDeniedException("Active worksite required");
        }
        Long site = employee.getWorksite().getId();
        SiteAccess.requireEmployee(employee, site);
        if (input == null || input.workday() == null) {
            throw new IllegalArgumentException("Choose a workday and 1 to 1440 minutes");
        }
        if (employee.getShiftTemplateId() != null) {
            throw new IllegalStateException("Scheduled overtime is sent automatically at checkout");
        }
        if (requests.findFirstByEmployeeIdAndWorkdayAndStatusIn(employee.getId(), input.workday(), ACTIVE_STATUSES).isPresent()) {
            throw new IllegalStateException("An active overtime request already exists for this workday");
        }
        ResolvedPeriods resolved = resolveMinutesAndPeriods(input.minutes(), input.periods());
        requireWorked(employee, input.workday(), resolved.totalMinutes(), resolved.periodsJson());
        OvertimeRequest previous = requests
            .findFirstByEmployeeIdAndWorkdayOrderByRevisionNumberDescIdDesc(employee.getId(), input.workday())
            .filter(r -> r.getStatus() == Status.REJECTED)
            .orElse(null);

        OvertimeRequest row = new OvertimeRequest();
        row.setEmployee(employee);
        row.setWorksiteId(site);
        row.setWorkday(input.workday());
        row.setMinutes(resolved.totalMinutes());
        row.setPeriodsJson(resolved.periodsJson());
        row.setReason(requiredText(input.reason()));
        row.setSubmittedAt(clock.instant());
        if (previous != null) {
            row.setPreviousRequestId(previous.getId());
            row.setRevisionNumber(previous.getRevisionNumber() + 1);
        }
        return Entry.from(requests.saveAndFlush(row));
    }

    @PutMapping("/employee/overtime/{id}")
    @Transactional
    public Entry amend(@PathVariable Long id, @RequestBody Amendment input) {
        User employee = users.findByIdForUpdate(access.actor().getId()).orElseThrow();
        if (employee.getWorksite() == null || !Boolean.TRUE.equals(employee.getWorksite().getActive())) {
            throw new AccessDeniedException("Active worksite required");
        }
        SiteAccess.requireEmployee(employee, employee.getWorksite().getId());
        OvertimeRequest row = requests.findById(id)
            .orElseThrow(() -> new IllegalArgumentException("Overtime request not found"));
        if (!row.getEmployee().getId().equals(employee.getId())) {
            throw new AccessDeniedException("You can only amend your own overtime request");
        }
        if (row.getStatus() != Status.PENDING) {
            throw new IllegalStateException("Only pending overtime requests can be amended");
        }
        if (input == null) {
            throw new IllegalArgumentException("Provide updated overtime details");
        }
        ResolvedPeriods resolved = resolveMinutesAndPeriods(input.minutes(), input.periods());
        requireWorked(employee, row.getWorkday(), resolved.totalMinutes(), resolved.periodsJson());
        row.setMinutes(resolved.totalMinutes());
        row.setPeriodsJson(resolved.periodsJson());
        row.setReason(requiredText(input.reason()));
        row.setSubmittedAt(clock.instant());
        return Entry.from(requests.saveAndFlush(row));
    }

    @GetMapping("/admin/overtime")
    public List<Entry> queue() {
        return requests.findByWorksiteIdOrderBySubmittedAtDesc(access.hrSite().getId())
            .stream().map(Entry::from).toList();
    }

    @PostMapping("/admin/overtime/{id}/decision")
    @Transactional
    public Entry decide(@PathVariable Long id, @RequestBody Decision decision) {
        Long site = access.hrSite().getId();
        User actor = access.actor();
        OvertimeRequest row = requests.findByIdAndWorksiteId(id, site)
            .orElseThrow(() -> new AccessDeniedException("Request unavailable for this site"));
        if (actor.getId().equals(row.getEmployee().getId())) {
            throw new AccessDeniedException("Cannot review your own request");
        }
        users.findByIdForUpdate(row.getEmployee().getId()).orElseThrow();
        SiteAccess.requireEmployee(row.getEmployee(), site);
        if (row.getAttendanceId() != null && payroll.existsByUserIdAndPayPeriodStartLessThanEqualAndPayPeriodEndGreaterThanEqual(
                row.getEmployee().getId(), row.getWorkday(), row.getWorkday()))
            throw new IllegalStateException("Payroll already exists for this date");
        if (!Boolean.TRUE.equals(row.getEmployee().getActive()) || row.getStatus() != Status.PENDING) {
            throw new IllegalStateException("Request is no longer eligible for review");
        }
        if (decision.status() != Status.APPROVED && decision.status() != Status.REJECTED) {
            throw new IllegalArgumentException("Choose approve or reject");
        }
        if (decision.version() == null || !decision.version().equals(row.getVersion()))
            throw new IllegalStateException("Overtime changed. Refresh before reviewing");
        if (row.getMinutes() <= 0) throw new IllegalStateException("No overtime remains");
        if (decision.status() == Status.APPROVED && row.getAttendanceId() == null)
            requireWorked(row.getEmployee(), row.getWorkday(), row.getMinutes(), row.getPeriodsJson());
        row.setDecisionNote(requiredText(decision.note()));
        row.setReviewedBy(actor.getId());
        row.setReviewedAt(clock.instant());
        row.setStatus(decision.status());
        return Entry.from(row);
    }

    private void requireWorked(User employee, LocalDate day, int minutes, String periods) {
        var row = attendance.findByUserIdAndDate(employee.getId(), day).orElse(null);
        com.hrms.service.ManualOvertime.requireWorked(row, employee.getWorksite().getId(), minutes, periods);
    }

    private record ResolvedPeriods(int totalMinutes, String periodsJson) {}

    private ResolvedPeriods resolveMinutesAndPeriods(Integer minutes, List<Period> periods) {
        if (periods != null && !periods.isEmpty()) {
            List<Period> sorted = new ArrayList<>(periods);
            for (Period p : sorted) {
                if (p == null || p.start() == null || p.end() == null || !p.end().isAfter(p.start())) {
                    throw new IllegalArgumentException("Each overtime period must have a valid start before end");
                }
            }
            sorted.sort(Comparator.comparing(Period::start));
            long total = 0;
            LocalTime previousEnd = null;
            for (Period p : sorted) {
                if (previousEnd != null && p.start().isBefore(previousEnd)) {
                    throw new IllegalArgumentException("Overtime periods cannot overlap");
                }
                total += Duration.between(p.start(), p.end()).toMinutes();
                previousEnd = p.end();
            }
            if (total < 1 || total > 1440) {
                throw new IllegalArgumentException("Choose a workday and 1 to 1440 minutes");
            }
            return new ResolvedPeriods((int) total, serializePeriods(sorted));
        }
        if (minutes == null || minutes < 1 || minutes > 1440) {
            throw new IllegalArgumentException("Choose a workday and 1 to 1440 minutes");
        }
        return new ResolvedPeriods(minutes, null);
    }

    private static String serializePeriods(List<Period> periods) {
        try {
            return PERIOD_MAPPER.writeValueAsString(periods);
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to serialize overtime periods");
        }
    }

    private static List<Period> parsePeriods(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return PERIOD_MAPPER.readValue(json, new TypeReference<List<Period>>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private String requiredText(String value) {
        if (value == null || value.isBlank() || value.length() > 500) {
            throw new IllegalArgumentException("Enter a reason of 1 to 500 characters");
        }
        return value.strip();
    }
}
