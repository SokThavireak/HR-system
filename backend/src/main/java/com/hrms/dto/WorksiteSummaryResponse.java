package com.hrms.dto;

import com.hrms.entity.Worksite;
import lombok.*;

/**
 * Safe worksite summary for employee and nested user DTOs.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class WorksiteSummaryResponse {
    private Long id;
    private String name;
    private Double geofenceRadiusMeters;
    private Boolean active;

    public static WorksiteSummaryResponse from(Worksite site) {
        if (site == null) {
            return null;
        }
        return WorksiteSummaryResponse.builder()
            .id(site.getId())
            .name(site.getName())
            .geofenceRadiusMeters(site.getGeofenceRadiusMeters())
            .active(site.getActive())
            .build();
    }
}
