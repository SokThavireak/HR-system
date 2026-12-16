package com.hrms.dto;

import com.hrms.entity.PerformanceReview;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PerformanceReviewResponse {
    private Long id;
    private UserSummaryResponse employee;
    private UserSummaryResponse reviewer;
    private LocalDate reviewPeriodStart;
    private LocalDate reviewPeriodEnd;
    private Integer qualityScore;
    private Integer productivityScore;
    private Integer communicationScore;
    private Integer teamworkScore;
    private Integer punctualityScore;
    private Double overallScore;
    private String feedback;
    private String goals;
    private String improvements;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public static PerformanceReviewResponse from(PerformanceReview pr) {
        if (pr == null) {
            return null;
        }
        return PerformanceReviewResponse.builder()
            .id(pr.getId())
            .employee(UserSummaryResponse.from(pr.getEmployee()))
            .reviewer(UserSummaryResponse.from(pr.getReviewer()))
            .reviewPeriodStart(pr.getReviewPeriodStart())
            .reviewPeriodEnd(pr.getReviewPeriodEnd())
            .qualityScore(pr.getQualityScore())
            .productivityScore(pr.getProductivityScore())
            .communicationScore(pr.getCommunicationScore())
            .teamworkScore(pr.getTeamworkScore())
            .punctualityScore(pr.getPunctualityScore())
            .overallScore(pr.getOverallScore())
            .feedback(pr.getFeedback())
            .goals(pr.getGoals())
            .improvements(pr.getImprovements())
            .createdAt(pr.getCreatedAt())
            .updatedAt(pr.getUpdatedAt())
            .build();
    }
}
