package com.hrms.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.hrms.entity.Department;
import com.hrms.entity.Position;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DepartmentResponse {
    private Long id;
    private String name;
    private String description;
    private UserSummaryResponse head;
    private List<PositionSummary> positions;

    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime createdAt;

    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime updatedAt;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class PositionSummary {
        private Long id;
        private String title;
        private String description;
        private BigDecimal minSalary;
        private BigDecimal maxSalary;

        public static PositionSummary from(Position p) {
            if (p == null) return null;
            return PositionSummary.builder()
                .id(p.getId())
                .title(p.getTitle())
                .description(p.getDescription())
                .minSalary(p.getMinSalary())
                .maxSalary(p.getMaxSalary())
                .build();
        }
    }

    public static DepartmentResponse from(Department d) {
        if (d == null) {
            return null;
        }
        return DepartmentResponse.builder()
            .id(d.getId())
            .name(d.getName())
            .description(d.getDescription())
            .head(d.getHead() != null && d.getHead().getWorksite() != null
                && d.getHead().getWorksite().getId().equals(d.getWorksiteId())
                ? UserSummaryResponse.from(d.getHead()) : null)
            .positions(d.getPositions() == null ? List.of() : d.getPositions().stream()
                .map(PositionSummary::from)
                .collect(Collectors.toList()))
            .createdAt(d.getCreatedAt())
            .updatedAt(d.getUpdatedAt())
            .build();
    }
}
