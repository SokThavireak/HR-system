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

    @HrRead
    @GetMapping
    public ResponseEntity<List<WorkScheduleResponse>> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(
            scheduleService.listForSite(from, to).stream().map(WorkScheduleResponse::from).toList());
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
