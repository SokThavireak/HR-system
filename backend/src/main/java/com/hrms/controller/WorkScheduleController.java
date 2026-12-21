package com.hrms.controller;

import com.hrms.dto.WorkScheduleResponse;
import com.hrms.service.WorkScheduleService;
import com.hrms.service.WorkScheduleService.ScheduleInput;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/schedules")
@PreAuthorize("hasAnyRole('HR_ADMIN', 'SUPER_ADMIN')")
@RequiredArgsConstructor
public class WorkScheduleController {

    private final WorkScheduleService scheduleService;
    private final com.hrms.service.SiteAccess access;

    @HrRead
    @GetMapping
    public ResponseEntity<List<WorkScheduleResponse>> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        boolean masked = access.attendanceViewer();
        return ResponseEntity.ok(scheduleService.listForSite(from, to).stream().map(s -> masked
            ? WorkScheduleResponse.builder().id(s.getId()).worksiteId(s.getWorksite().getId())
                .startDate(s.getStartDate()).endDate(s.getEndDate()).active(s.getActive()).build()
            : WorkScheduleResponse.from(s)).toList());
    }

    @PostMapping
    public ResponseEntity<WorkScheduleResponse> create(@RequestBody ScheduleInput input) {
        return ResponseEntity.ok(WorkScheduleResponse.from(scheduleService.createSchedule(input)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<WorkScheduleResponse> update(@PathVariable Long id, @RequestBody ScheduleInput input) {
        return ResponseEntity.ok(WorkScheduleResponse.from(scheduleService.updateSchedule(id, input)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        scheduleService.deactivateSchedule(id);
        return ResponseEntity.noContent().build();
    }
}
