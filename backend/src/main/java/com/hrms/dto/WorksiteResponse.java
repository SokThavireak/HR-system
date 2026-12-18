package com.hrms.dto;

import com.hrms.entity.Worksite;
import lombok.*;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class WorksiteResponse {
    private Long id;
    private String name;
    private Double latitude;
    private Double longitude;
    private Double geofenceRadiusMeters;
    private String timezone;
    private Boolean active;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public static WorksiteResponse from(Worksite site) {
        if (site == null) {
            return null;
        }
        return WorksiteResponse.builder()
            .id(site.getId())
            .name(site.getName())
            .latitude(site.getLatitude())
            .longitude(site.getLongitude())
            .geofenceRadiusMeters(site.getGeofenceRadiusMeters())
            .timezone(site.getTimezone())
            .active(site.getActive())
            .createdAt(site.getCreatedAt())
            .updatedAt(site.getUpdatedAt())
            .build();
    }
}
