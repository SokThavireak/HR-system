package com.hrms.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.hrms.entity.Department;
import com.hrms.entity.Position;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PositionResponse {
    private Long id;
    private String title;
    private String description;
    private DepartmentSummary department;
    private BigDecimal minSalary;
    private BigDecimal maxSalary;

    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime createdAt;

    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime updatedAt;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class DepartmentSummary {
        private Long id;
        private String name;
        private String description;

        public static DepartmentSummary from(Department d) {
            if (d == null) return null;
            return DepartmentSummary.builder()
                .id(d.getId())
                .name(d.getName())
                .description(d.getDescription())
                .build();
        }
    }

    public static PositionResponse from(Position p) {
        if (p == null) {
            return null;
        }
        return PositionResponse.builder()
            .id(p.getId())
            .title(p.getTitle())
            .description(p.getDescription())
            .department(DepartmentSummary.from(p.getDepartment()))
            .minSalary(p.getMinSalary())
            .maxSalary(p.getMaxSalary())
            .createdAt(p.getCreatedAt())
            .updatedAt(p.getUpdatedAt())
            .build();
    }
}
