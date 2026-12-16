package com.hrms.dto;

import lombok.*;

import java.time.Instant;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LocationAttendanceRequest {
    private Double latitude;
    private Double longitude;
    private Double accuracyMeters;
    private Instant capturedAt;
    private String idempotencyKey;
    private String note;
}
