package com.hrms.service;

import com.hrms.entity.Worksite;
import com.hrms.dto.LocationAttendanceRequest;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LocationPolicyTest {
    private final Instant receipt = Instant.parse("2026-01-01T12:00:00Z");
    private final Worksite site = Worksite.builder().latitude(0d).longitude(0d).build();

    private double check(double distance, Double accuracy, long ageMs) {
        var request = LocationAttendanceRequest.builder().latitude(Math.toDegrees(distance / 6371000))
            .longitude(0d).accuracyMeters(accuracy).capturedAt(receipt.minusMillis(ageMs)).build();
        return AttendanceService.validateLocationAndComputeDistance(request, site, receipt);
    }

    @Test void inclusiveDistanceAndTime() {
        assertEquals(80, check(80, 20d, 60000), 1e-8);
        assertEquals(100, check(100, 0d, 0), 1e-8);
        assertEquals(0, check(0, 100d, 1));
    }

    @Test void invalidReadingsFailClosed() {
        assertThrows(IllegalArgumentException.class, () -> check(80, 20.01, 1));
        assertThrows(IllegalArgumentException.class, () -> check(0, 1d, 60001));
        assertThrows(IllegalArgumentException.class, () -> check(0, 1d, -1));
        assertThrows(IllegalArgumentException.class, () -> check(0, null, 0));
        assertThrows(IllegalArgumentException.class, () -> check(0, Double.NaN, 0));
        assertThrows(IllegalArgumentException.class, () -> check(Double.NaN, 0d, 0));
        assertThrows(IllegalArgumentException.class, () -> check(0, -1d, 0));
    }
}
