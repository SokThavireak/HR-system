package com.hrms.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.entity.Attendance;
import java.time.*;
import java.util.List;

public final class ManualOvertime {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private record Period(LocalTime start, LocalTime end) {}

    private ManualOvertime() {}

    public static void requireWorked(Attendance row, Long site, int minutes, String periodsJson) {
        if (row == null || row.getClockInTime() == null || row.getClockOutTime() == null
                || row.awaitingReturn() || minutes <= 0
                || (row.getCheckInWorksiteId() != null && !site.equals(row.getCheckInWorksiteId()))) {
            throw new IllegalStateException("Completed attendance at this worksite is required");
        }
        ZoneId zone = row.getWorksiteTimezone() == null ? row.getUser().getWorksite().resolvedZoneId()
            : ZoneId.of(row.getWorksiteTimezone());
        Instant start = row.getClockInAt() == null ? row.getClockInTime().atZone(zone).toInstant() : row.getClockInAt();
        Instant end = row.getClockOutAt() == null ? row.getClockOutTime().atZone(zone).toInstant() : row.getClockOutAt();
        Instant cutoff = row.getScheduledEndAt();
        if (cutoff == null && row.getUser().getWorkEndTime() != null) {
            LocalTime finish = row.getUser().getWorkEndTime();
            LocalTime begin = row.getUser().getWorkStartTime();
            LocalDate date = row.getDate();
            if (begin != null && finish.isBefore(begin)) date = date.plusDays(1);
            cutoff = date.atTime(finish).atZone(zone).toInstant();
        }
        if (cutoff == null) {
            // Legacy unscheduled attendance uses eight regular worked hours.
            long worked = overlapMinutes(start, end, row);
            if (row.getHoursWorked() != null)
                worked = Math.min(worked, Math.round(row.getHoursWorked() * 60));
            long extra = Math.max(0, worked - 480);
            // Count backwards through the actual worked segments.
            Instant back = end.minusSeconds(extra * 60);
            if (row.getReturnAt() != null && row.getLunchOut() != null && back.isBefore(row.getReturnAt()))
                back = back.minus(Duration.between(row.getLunchOut(), row.getReturnAt()));
            cutoff = back;
        }
        Instant eligible = cutoff.isAfter(start) ? cutoff : start;
        if (minutes > overlapMinutes(eligible, end, row))
            throw new IllegalStateException("Claim exceeds overtime supported by completed punches");
        if (periodsJson == null) return;
        List<Period> periods;
        try {
            periods = JSON.readValue(periodsJson, new TypeReference<List<Period>>() {});
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Invalid recorded overtime periods", e);
        }
        long total = 0;
        java.util.List<Instant[]> ranges = new java.util.ArrayList<>();
        for (Period period : periods) {
            LocalDate date = row.getDate();
            Instant from = date.atTime(period.start()).atZone(zone).toInstant();
            if (from.isBefore(eligible) && end.atZone(zone).toLocalDate().isAfter(date))
                date = date.plusDays(1);
            from = date.atTime(period.start()).atZone(zone).toInstant();
            Instant until = date.atTime(period.end()).atZone(zone).toInstant();
            long duration = Duration.between(from, until).toMinutes();
            if (duration <= 0 || from.isBefore(eligible) || until.isAfter(end)
                    || overlapMinutes(from, until, row) != duration)
                throw new IllegalStateException("Overtime period falls outside recorded work");
            total += duration;
            ranges.add(new Instant[]{from, until});
        }
        ranges.sort(java.util.Comparator.comparing(range -> range[0]));
        for (int i = 1; i < ranges.size(); i++) {
            if (ranges.get(i)[0].isBefore(ranges.get(i - 1)[1]))
                throw new IllegalStateException("Overtime periods overlap");
        }
        if (total != minutes) throw new IllegalStateException("Overtime period total has changed");
    }

    private static long overlapMinutes(Instant from, Instant until, Attendance row) {
        if (!until.isAfter(from)) return 0;
        Duration worked = Duration.between(from, until);
        if (row.getLunchOut() != null && row.getReturnAt() != null) {
            Instant left = row.getLunchOut().isAfter(from) ? row.getLunchOut() : from;
            Instant right = row.getReturnAt().isBefore(until) ? row.getReturnAt() : until;
            if (right.isAfter(left)) worked = worked.minus(Duration.between(left, right));
        }
        return worked.toMinutes();
    }
}
