package com.hrms.controller;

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
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OvertimeController {
    private final SiteAccess access;
    private final OvertimeRequestRepository requests;
    private final Clock clock;

    public record Submission(LocalDate workday, int minutes, String reason) {}
    public record Decision(Status status, String note) {}
    public record Entry(Long id, String employeeId, String name, LocalDate workday, int minutes,
                        String reason, Status status, Instant submittedAt, Instant reviewedAt, String decisionNote) {
        static Entry from(OvertimeRequest row) {
            User employee = row.getEmployee();
            return new Entry(row.getId(), employee.getEmployeeId(),
                employee.getFirstName() + " " + employee.getLastName(), row.getWorkday(), row.getMinutes(),
                row.getReason(), row.getStatus(), row.getSubmittedAt(), row.getReviewedAt(), row.getDecisionNote());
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
        User employee = access.actor();
        if (employee.getWorksite() == null || !Boolean.TRUE.equals(employee.getWorksite().getActive())) {
            throw new AccessDeniedException("Active worksite required");
        }
        Long site = employee.getWorksite().getId();
        SiteAccess.requireEmployee(employee, site);
        if (input.workday() == null || input.minutes() < 1 || input.minutes() > 1440) {
            throw new IllegalArgumentException("Choose a workday and 1 to 1440 minutes");
        }
        OvertimeRequest row = new OvertimeRequest();
        row.setEmployee(employee);
        row.setWorksiteId(site);
        row.setWorkday(input.workday());
        row.setMinutes(input.minutes());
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
        SiteAccess.requireEmployee(row.getEmployee(), site);
        if (!Boolean.TRUE.equals(row.getEmployee().getActive()) || row.getStatus() != Status.PENDING) {
            throw new IllegalStateException("Request is no longer eligible for review");
        }
        if (decision.status() != Status.APPROVED && decision.status() != Status.REJECTED) {
            throw new IllegalArgumentException("Choose approve or reject");
        }
        row.setDecisionNote(requiredText(decision.note()));
        row.setReviewedBy(actor.getId());
        row.setReviewedAt(clock.instant());
        row.setStatus(decision.status());
        return Entry.from(row);
    }

    private String requiredText(String value) {
        if (value == null || value.isBlank() || value.length() > 500) {
            throw new IllegalArgumentException("Enter a reason of 1 to 500 characters");
        }
        return value.strip();
    }
}
