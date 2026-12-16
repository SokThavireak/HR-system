package com.hrms.service;

import static com.hrms.config.AppAttendanceProperties.*;

import com.hrms.entity.Role;
import com.hrms.dto.LocationAttendanceRequest;
import com.hrms.entity.Attendance;
import com.hrms.entity.Attendance.AttendanceStatus;
import com.hrms.entity.User;
import com.hrms.entity.Worksite;
import com.hrms.repository.AttendanceRepository;
import com.hrms.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * Single authoritative attendance service used by all web and Telegram check-in/out entry points.
 * Resolves employee identity and assigned worksite on the server, validates location policy
 * in unrounded metres, serializes concurrent attempts per employee, and preserves original
 * check-in worksite snapshots. Never logs raw employee coordinates.
 */
@Service
@RequiredArgsConstructor
public class AttendanceService {

    private static final Logger log = LoggerFactory.getLogger(AttendanceService.class);
    private static final double EARTH_RADIUS_METERS = 6_371_000.0;

    private final AttendanceRepository attendanceRepo;
    private final UserRepository userRepo;
    private final java.time.Clock clock;

    @Transactional
    public Attendance clockIn(Long userId, LocationAttendanceRequest req, String source) {
        Instant received = clock.instant();
        User user = userRepo.findByIdForUpdate(userId)
            .orElseThrow(() -> new RuntimeException("User not found"));
        ensureActive(user);
        Worksite site = requireAssignedActiveWorksite(user);
        double exactDistance = validateLocationAndComputeDistance(req, site, received);

        LocalDate today = LocalDate.now();
        Attendance existing = attendanceRepo.findByUserIdAndDate(userId, today).orElse(null);

        String idempotencyKey = normalizeKey(req != null ? req.getIdempotencyKey() : null);
        if (existing != null && idempotencyKey != null && idempotencyKey.equals(existing.getCheckInIdempotencyKey())) {
            log.info("[Attendance] Idempotent clock-in replay for userId={} attendanceId={}", userId, existing.getId());
            return existing;
        }
        if (existing != null && existing.getClockInTime() != null) {
            throw new IllegalStateException("Already clocked in for today");
        }


        LocalDateTime now = LocalDateTime.now();
        Attendance attendance = Attendance.builder()
            .user(user)
            .date(today)
            .clockInTime(now)
            .status(getStatus(now))
            .clockInNote(req.getNote())
            .checkInWorksiteId(site.getId())
            .checkInWorksiteName(site.getName())
            .checkInDistanceMeters(roundMeters(exactDistance))
            .checkInAccuracyMeters(roundMeters(req.getAccuracyMeters()))
            .checkInIdempotencyKey(idempotencyKey)
            .source(StringUtils.hasText(source) ? source : "WEB")
            .build();
        Attendance saved = attendanceRepo.save(attendance);
        log.info("[Attendance] Clock-in persisted userId={} worksiteId={} source={} distanceM={}",
            userId, site.getId(), saved.getSource(), saved.getCheckInDistanceMeters());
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

        LocalDate today = LocalDate.now();
        Attendance existing = attendanceRepo.findByUserIdAndDate(userId, today).orElse(null);

        String idempotencyKey = normalizeKey(req != null ? req.getIdempotencyKey() : null);
        if (existing != null && existing.getClockOutTime() != null
                && idempotencyKey != null && idempotencyKey.equals(existing.getCheckOutIdempotencyKey())) {
            log.info("[Attendance] Idempotent clock-out replay for userId={} attendanceId={}", userId, existing.getId());
            return existing;
        }
        if (existing == null || existing.getClockInTime() == null) {
            throw new IllegalStateException("No open check-in found for today");
        }
        if (existing.getClockOutTime() != null) {
            throw new IllegalStateException("Already clocked out today");
        }


        LocalDateTime now = LocalDateTime.now();
        existing.setClockOutTime(now);
        calculateHours(existing);
        if (StringUtils.hasText(req.getNote())) {
            existing.setClockOutNote(req.getNote());
        }
        existing.setCheckOutWorksiteId(site.getId());
        existing.setCheckOutWorksiteName(site.getName());
        existing.setCheckOutDistanceMeters(roundMeters(exactDistance));
        existing.setCheckOutAccuracyMeters(roundMeters(req.getAccuracyMeters()));
        existing.setCheckOutIdempotencyKey(idempotencyKey);

        Attendance saved = attendanceRepo.save(existing);
        log.info("[Attendance] Clock-out persisted userId={} worksiteId={} source={} distanceM={}",
            userId, site.getId(), source, saved.getCheckOutDistanceMeters());
        return saved;
    }

    public Attendance findByUserAndDate(Long userId, LocalDate date) {
        return attendanceRepo.findByUserIdAndDate(userId, date).orElse(null);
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
        double hours = ChronoUnit.MINUTES.between(row.getClockInTime(), row.getClockOutTime()) / 60.0;
        row.setHoursWorked(Math.round(hours * 100.0) / 100.0);
        row.setOvertimeHours(Math.round(Math.max(0, hours - 8.0) * 100.0) / 100.0);
    }

    // Caller holds the employee lock and commits this with the independent review.
    public void applyCorrection(User user, com.hrms.entity.AttendanceCorrection change) {
        LocalDate date = change.getAfterIn().toLocalDate();
        Attendance row = attendanceRepo.findByUserIdAndDate(user.getId(), date)
            .orElseGet(() -> Attendance.builder().date(date).user(user).build());
        if (!java.util.Objects.equals(row.getId(), change.getOriginalId())
                || !java.util.Objects.equals(row.getVersion(), change.getOriginalVersion())) {
            throw new IllegalStateException("Attendance changed since submission. Submit a fresh request.");
        }
        row.setClockInTime(change.getAfterIn());
        row.setClockOutTime(change.getAfterOut());
        row.setStatus(getStatus(change.getAfterIn()));
        row.setSource("CORRECTION");
        calculateHours(row);
        attendanceRepo.save(row);
    }

    private AttendanceStatus getStatus(LocalDateTime clockIn) {
        return clockIn.getHour() > 9 || (clockIn.getHour() == 9 && clockIn.getMinute() > 15)
            ? AttendanceStatus.LATE : AttendanceStatus.PRESENT;
    }
}
