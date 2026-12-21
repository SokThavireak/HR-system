package com.hrms.service;

import static com.hrms.config.AppAttendanceProperties.*;

import com.hrms.dto.LocationAttendanceRequest;
import com.hrms.entity.Attendance;
import com.hrms.entity.Attendance.AttendanceStatus;
import com.hrms.entity.AttendanceCorrection;
import com.hrms.entity.Role;
import com.hrms.entity.User;
import com.hrms.entity.WorkSchedule;
import com.hrms.entity.Worksite;
import com.hrms.repository.AttendanceRepository;
import com.hrms.repository.UserRepository;
import com.hrms.repository.WorkScheduleRepository;
import com.hrms.repository.WorksiteRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Single authoritative attendance service used by all web and Telegram check-in/out entry points.
 * Resolves employee identity and assigned worksite on the server, validates location policy
 * in unrounded metres, supports scheduled overnight shifts in worksite-local time,
 * serializes concurrent attempts per employee, and preserves original check-in worksite snapshots.
 * Never logs raw employee coordinates.
 */
@Service
@RequiredArgsConstructor
public class AttendanceService {

    private static final Logger log = LoggerFactory.getLogger(AttendanceService.class);
    private static final double EARTH_RADIUS_METERS = 6_371_000.0;

    private final AttendanceRepository attendanceRepo;
    private final UserRepository userRepo;
    private final WorkScheduleRepository scheduleRepo;
    private final WorksiteRepository worksiteRepo;
    private final Clock clock;
    private final ShiftRules rules;

    @Transactional
    public Attendance clockIn(Long userId, LocationAttendanceRequest req, String source) {
        Instant received = clock.instant();
        User user = userRepo.findByIdForUpdate(userId)
            .orElseThrow(() -> new RuntimeException("User not found"));
        ensureActive(user);
        Worksite site = requireAssignedActiveWorksite(user);
        double exactDistance = validateLocationAndComputeDistance(req, site, received);

        String idempotencyKey = normalizeKey(req != null ? req.getIdempotencyKey() : null);

        // Check for an already-open shift (including an overnight shift from yesterday)
        Optional<Attendance> openOpt = attendanceRepo
            .findFirstByUserIdAndClockInTimeIsNotNullAndClockOutTimeIsNullOrderByClockInTimeDesc(userId);
        if (openOpt.isPresent()) {
            Attendance open = openOpt.get();
            if (idempotencyKey != null && (idempotencyKey.equals(open.getCheckInIdempotencyKey())
                    || idempotencyKey.equals(open.getReturnKey()))) {
                log.info("[Attendance] Idempotent clock-in replay for userId={} attendanceId={}", userId, open.getId());
                return open;
            }
            throw new IllegalStateException("Already clocked in — please check out before starting a new shift");
        }

        ZoneId siteZone = site.resolvedZoneId();
        ZonedDateTime localZdt = ZonedDateTime.ofInstant(received, siteZone);
        LocalDateTime now = localZdt.toLocalDateTime();

        WorkSchedule matchedSchedule = findMatchingSchedule(userId, site.getId(), received);
        var template = rules.template(user, site);
        LocalDate workday = matchedSchedule != null ? matchedSchedule.getStartDate() : rules.workday(user, now, template);

        Attendance existing = attendanceRepo.findByUserIdAndDate(userId, workday).orElse(null);
        if (existing != null && idempotencyKey != null && idempotencyKey.equals(existing.getCheckInIdempotencyKey())) {
            log.info("[Attendance] Idempotent clock-in replay for userId={} attendanceId={}", userId, existing.getId());
            return existing;
        }
        if (existing != null && existing.getClockInTime() != null) {
            if (idempotencyKey != null && idempotencyKey.equals(existing.getReturnKey())) return existing;
            if (!existing.awaitingReturn() || !site.getId().equals(existing.getCheckInWorksiteId()))
                throw new IllegalStateException("Already clocked in for today");
            if (!received.isAfter(existing.getLunchOut()) || !received.isBefore(existing.getScheduledEndAt()))
                throw new IllegalStateException("Submit a correction for the missing return");
            existing.setReturnAt(received);
            rules.lateness(existing);
            existing.setReturnKey(idempotencyKey);
            existing.setClockOutAt(null);
            existing.setClockOutTime(null);
            existing.setCheckOutIdempotencyKey(null);
            existing.setCheckOutWorksiteName(null);
            existing.setCheckOutWorksiteId(null);
            existing.setCheckOutDistanceMeters(null);
            existing.setCheckOutAccuracyMeters(null);
            existing.setClockOutNote(null);
            return attendanceRepo.save(existing);
        }

        Attendance attendance = Attendance.builder()
            .user(user)
            .date(workday)
            .clockInTime(now)
            .clockInAt(received)
            .status(getStatus(now, received, matchedSchedule))
            .clockInNote(req.getNote())
            .checkInWorksiteId(site.getId())
            .checkInWorksiteName(site.getName())
            .checkInDistanceMeters(roundMeters(exactDistance))
            .checkInAccuracyMeters(roundMeters(req.getAccuracyMeters()))
            .checkInIdempotencyKey(idempotencyKey)
            .source(StringUtils.hasText(source) ? source : "WEB")
            .worksiteTimezone(siteZone.getId())
            .scheduleId(matchedSchedule != null ? matchedSchedule.getId() : null)
            .scheduledStartAt(matchedSchedule != null ? matchedSchedule.getScheduledStartAt() : null)
            .scheduledEndAt(matchedSchedule != null ? matchedSchedule.getScheduledEndAt() : null)
            .cutoffInclusive(matchedSchedule != null && Boolean.TRUE.equals(matchedSchedule.getCutoffInclusive()))
            .graceMinutes(matchedSchedule != null ? matchedSchedule.getGraceMinutes() : null)
            .build();

        rules.snapshot(attendance, template, siteZone);
        Attendance saved = attendanceRepo.save(attendance);
        log.info("[Attendance] Clock-in persisted userId={} worksiteId={} source={} distanceM={} scheduled={}",
            userId, site.getId(), saved.getSource(), saved.getCheckInDistanceMeters(), matchedSchedule != null);
        return saved;
    }

    @Transactional
    public Attendance clockOut(Long userId, LocationAttendanceRequest req, String source) {
        Instant received = clock.instant();
        User user = userRepo.findByIdForUpdate(userId)
            .orElseThrow(() -> new RuntimeException("User not found"));
        ensureActive(user);
        Worksite site = requireAssignedActiveWorksite(user);
        double exactDistance = validateLocationAndComputeDistance(req, site, received);

        String idempotencyKey = normalizeKey(req != null ? req.getIdempotencyKey() : null);

        // First check for an open shift (supports overnight shifts crossing midnight)
        Attendance existing = attendanceRepo
            .findFirstByUserIdAndClockInTimeIsNotNullAndClockOutTimeIsNullOrderByClockInTimeDesc(userId)
            .orElse(null);

        if (existing == null) {
            // Check idempotent replay against latest saved punch
            List<Attendance> latest = attendanceRepo.latestPunch(userId, PageRequest.of(0, 1));
            if (!latest.isEmpty()) {
                Attendance last = latest.get(0);
                if (last.getClockOutTime() != null && idempotencyKey != null
                        && idempotencyKey.equals(last.getCheckOutIdempotencyKey())) {
                    log.info("[Attendance] Idempotent clock-out replay for userId={} attendanceId={}", userId, last.getId());
                    return last;
                }
            }
            LocalDate localToday = ZonedDateTime.ofInstant(received, site.resolvedZoneId()).toLocalDate();
            Attendance todayRow = attendanceRepo.findByUserIdAndDate(userId, localToday).orElse(null);
            if (todayRow != null && todayRow.getClockOutTime() != null) {
                throw new IllegalStateException("Already clocked out today");
            }
            throw new IllegalStateException("No open check-in found");
        }

        if (existing.getCheckInWorksiteId() != null && !site.getId().equals(existing.getCheckInWorksiteId()))
            throw new IllegalStateException("Worksite changed. Ask HR to review this shift.");
        if (idempotencyKey != null && idempotencyKey.equals(existing.getLunchKey())) return existing;
        if (existing.getLunchDue() != null && existing.getLunchOut() == null
                && received.isBefore(existing.getLunchDue())) {
            existing.setLunchOut(received);
            existing.setLunchKey(idempotencyKey);
        }
        ZoneId shiftZone = resolveShiftZone(existing, site);
        LocalDateTime now = ZonedDateTime.ofInstant(received, shiftZone).toLocalDateTime();
        existing.setClockOutTime(now);
        existing.setClockOutAt(received);
        if (existing.getWorksiteTimezone() == null) {
            existing.setWorksiteTimezone(shiftZone.getId());
        }
        calculateHours(existing);
        if (StringUtils.hasText(req.getNote())) {
            existing.setClockOutNote(req.getNote());
        }
        existing.setCheckOutWorksiteId(site.getId());
        existing.setCheckOutWorksiteName(site.getName());
        existing.setCheckOutDistanceMeters(roundMeters(exactDistance));
        existing.setCheckOutAccuracyMeters(roundMeters(req.getAccuracyMeters()));
        existing.setCheckOutIdempotencyKey(idempotencyKey);

        rules.detect(existing);
        Attendance saved = attendanceRepo.save(existing);
        log.info("[Attendance] Clock-out persisted userId={} worksiteId={} source={} distanceM={}",
            userId, site.getId(), source, saved.getCheckOutDistanceMeters());
        return saved;
    }

    public Attendance findByUserAndDate(Long userId, LocalDate date) {
        return attendanceRepo.findByUserIdAndDate(userId, date).orElse(null);
    }

    public Optional<Attendance> findOpenShift(Long userId) {
        return attendanceRepo.findFirstByUserIdAndClockInTimeIsNotNullAndClockOutTimeIsNullOrderByClockInTimeDesc(userId);
    }

    public Instant nowInstant() {
        return clock.instant();
    }

    public LocalDate currentDateFor(User user) {
        ZoneId zone = user != null && user.getWorksite() != null
            ? user.getWorksite().resolvedZoneId()
            : ZoneId.of(DEFAULT_TIMEZONE);
        return ZonedDateTime.ofInstant(clock.instant(), zone).toLocalDate();
    }

    private WorkSchedule findMatchingSchedule(Long userId, Long worksiteId, Instant punchInstant) {
        Instant windowStart = punchInstant;
        Instant windowEnd = punchInstant.plus(SCHEDULE_MATCH_EARLY_HOURS, ChronoUnit.HOURS);
        List<WorkSchedule> candidates = scheduleRepo.findMatchingForPunch(userId, windowStart, windowEnd);
        return candidates.stream()
            .filter(s -> s.getWorksite() != null && Objects.equals(s.getWorksite().getId(), worksiteId))
            .findFirst()
            .orElse(null);
    }

    private ZoneId resolveShiftZone(Attendance row, Worksite fallbackSite) {
        if (StringUtils.hasText(row.getWorksiteTimezone())) {
            try {
                return ZoneId.of(row.getWorksiteTimezone().trim());
            } catch (Exception ignored) {}
        }
        return fallbackSite != null ? fallbackSite.resolvedZoneId() : ZoneId.of(DEFAULT_TIMEZONE);
    }

    public static double calculateDistanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double sinLat = Math.sin(dLat / 2.0);
        double sinLon = Math.sin(dLon / 2.0);
        double a = sinLat * sinLat
            + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * sinLon * sinLon;
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
        return EARTH_RADIUS_METERS * c;
    }

    private void ensureActive(User user) {
        if (!Boolean.TRUE.equals(user.getActive()) || !SiteAccess.onlyRole(user, Role.RoleName.ROLE_EMPLOYEE)) {
            throw new AccessDeniedException("An active employee account is required");
        }
    }

    private Worksite requireAssignedActiveWorksite(User user) {
        Worksite site = user.getWorksite();
        if (site == null) {
            throw new IllegalArgumentException(
                "You are not assigned to a worksite yet. Please contact your Super Admin to assign your worksite before checking in or out.");
        }
        if (!Boolean.TRUE.equals(site.getActive())) {
            throw new IllegalArgumentException(
                "Your assigned worksite is inactive. Please contact your Super Admin.");
        }
        return site;
    }

    static double validateLocationAndComputeDistance(LocationAttendanceRequest req, Worksite site, Instant received) {
        if (req == null) {
            throw new IllegalArgumentException("Fresh location coordinates, accuracy, and timestamp are required");
        }
        Double lat = req.getLatitude();
        Double lng = req.getLongitude();
        if (lat == null || lng == null || !Double.isFinite(lat) || !Double.isFinite(lng)) {
            throw new IllegalArgumentException("Valid finite latitude and longitude are required");
        }
        if (lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) {
            throw new IllegalArgumentException("Coordinates out of valid range (-90..90, -180..180)");
        }

        Instant capturedAt = req.getCapturedAt();
        if (capturedAt == null) {
            throw new IllegalArgumentException("Location reading timestamp (capturedAt) is required");
        }
        if (capturedAt.isAfter(received) || capturedAt.isBefore(received.minusSeconds(MAX_AGE_SECONDS))) {
            throw new IllegalArgumentException("Use a current location captured within the last 60 seconds");
        }
        Double accuracy = req.getAccuracyMeters();
        if (accuracy == null || !Double.isFinite(accuracy) || accuracy < 0) {
            throw new IllegalArgumentException("A valid horizontal accuracy in metres is required");
        }
        double distance = calculateDistanceMeters(lat, lng, site.getLatitude(), site.getLongitude());
        if (!Double.isFinite(distance) || distance + accuracy > RADIUS_METRES) {
            throw new IllegalArgumentException("Distance plus GPS uncertainty exceeds 100 m. Move closer or retry with a better signal.");
        }
        return distance;
    }

    private String normalizeKey(String key) {
        if (!StringUtils.hasText(key)) {
            return null;
        }
        String trimmed = key.trim();
        return trimmed.length() > 128 ? trimmed.substring(0, 128) : trimmed;
    }

    private double roundMeters(double meters) {
        return Math.round(meters * 100.0) / 100.0;
    }

    private void calculateHours(Attendance row) {
        long minutes;
        if (row.getClockInAt() != null && row.getClockOutAt() != null) {
            minutes = ChronoUnit.MINUTES.between(row.getClockInAt(), row.getClockOutAt());
        } else {
            minutes = ChronoUnit.MINUTES.between(row.getClockInTime(), row.getClockOutTime());
        }
        if (row.getLunchOut() != null && row.getReturnAt() != null) {
            if (row.getLunchOut().isBefore(row.getClockInAt()) || !row.getReturnAt().isAfter(row.getLunchOut())
                    || !row.getClockOutAt().isAfter(row.getReturnAt()))
                throw new IllegalArgumentException("Check the order of the lunch and shift punches");
            minutes = ChronoUnit.MINUTES.between(row.getClockInAt(), row.getLunchOut())
                + ChronoUnit.MINUTES.between(row.getReturnAt(), row.getClockOutAt());
        }
        double hours = Math.max(0, minutes) / 60.0;
        row.setHoursWorked(Math.round(hours * 100.0) / 100.0);
        row.setOvertimeHours(Math.round(Math.max(0, hours - 8.0) * 100.0) / 100.0);
    }

    // Caller holds the employee lock and commits this with the independent review.
    public Attendance applyCorrection(User user, AttendanceCorrection change) {
        LocalDate workday = change.getWorkday() != null
            ? change.getWorkday()
            : change.getAfterIn().toLocalDate();

        Attendance row;
        if (change.getOriginalId() != null) {
            row = attendanceRepo.findById(change.getOriginalId())
                .orElseThrow(() -> new IllegalStateException("Original attendance record no longer exists"));
            if (!Objects.equals(row.getUser().getId(), user.getId())
                    || !Objects.equals(row.getVersion(), change.getOriginalVersion())) {
                throw new IllegalStateException("Attendance changed since submission. Submit a fresh request.");
            }
        } else {
            row = attendanceRepo.findByUserIdAndDate(user.getId(), workday)
                .orElseGet(() -> Attendance.builder().date(workday).user(user).build());
            if (!Objects.equals(row.getId(), change.getOriginalId())
                    || !Objects.equals(row.getVersion(), change.getOriginalVersion())) {
                throw new IllegalStateException("Attendance changed since submission. Submit a fresh request.");
            }
        }

        Worksite site = change.getSiteId() != null
            ? worksiteRepo.findById(change.getSiteId()).orElse(user.getWorksite())
            : user.getWorksite();
        ZoneId zone = site != null ? site.resolvedZoneId() : ZoneId.of(DEFAULT_TIMEZONE);

        row.setClockInTime(change.getAfterIn());
        row.setClockOutTime(change.getAfterOut());
        row.setClockInAt(change.getAfterIn().atZone(zone).toInstant());
        row.setClockOutAt(change.getAfterOut().atZone(zone).toInstant());
        if (row.getWorksiteTimezone() == null) {
            row.setWorksiteTimezone(zone.getId());
        }
        if (row.getCheckInWorksiteId() == null && site != null) {
            row.setCheckInWorksiteId(site.getId());
            row.setCheckInWorksiteName(site.getName());
        }
        if (row.getCheckOutWorksiteId() == null && site != null) {
            row.setCheckOutWorksiteId(site.getId());
            row.setCheckOutWorksiteName(site.getName());
        }
        row.setStatus(getStatus(change.getAfterIn(), row.getClockInAt(), null));
        row.setSource("CORRECTION");
        if (row.getId() == null) rules.snapshot(row, rules.template(user, site), zone);
        if (change.getReturnTime() != null) row.setReturnAt(change.getReturnTime().atZone(zone).toInstant());
        if (row.awaitingReturn()) throw new IllegalArgumentException("A missing lunch return requires a return time");
        rules.lateness(row);
        calculateHours(row);
        attendanceRepo.saveAndFlush(row);
        rules.detect(row);
        return row;
    }

    private AttendanceStatus getStatus(LocalDateTime clockIn, Instant clockInInstant, WorkSchedule schedule) {
        if (schedule != null && schedule.getScheduledStartAt() != null && clockInInstant != null) {
            return clockInInstant.isAfter(schedule.getScheduledStartAt().plus(15, ChronoUnit.MINUTES))
                ? AttendanceStatus.LATE : AttendanceStatus.PRESENT;
        }
        return clockIn.getHour() > 9 || (clockIn.getHour() == 9 && clockIn.getMinute() > 15)
            ? AttendanceStatus.LATE : AttendanceStatus.PRESENT;
    }
}
