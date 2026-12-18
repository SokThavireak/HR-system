package com.hrms.controller;

import com.hrms.dto.PerformanceReviewResponse;
import com.hrms.entity.PerformanceReview;
import com.hrms.entity.User;
import com.hrms.repository.PerformanceReviewRepository;
import com.hrms.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/performance")
@PreAuthorize("hasAnyRole('HR_ADMIN', 'SUPER_ADMIN')")
@RequiredArgsConstructor
public class AdminPerformanceController {

    private final com.hrms.service.SiteAccess access;
    private final PerformanceReviewRepository repo;
    private final UserRepository userRepo;

    @HrRead
    @GetMapping
    public Page<PerformanceReviewResponse> getReviews(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "1000") int size,
            @RequestParam(required = false) String employeeId) {
        Page<PerformanceReview> result;
        if (employeeId != null && !employeeId.trim().isEmpty()) {
            result = repo.findByEmployee_WorksiteIdAndEmployee_EmployeeIdOrderByCreatedAtDesc(access.hrSite().getId(), employeeId, PageRequest.of(page, size));
        } else {
            result = repo.findByEmployee_WorksiteIdOrderByCreatedAtDesc(access.hrSite().getId(), PageRequest.of(page, size));
        }
        return result.map(PerformanceReviewResponse::from);
    }

    @PostMapping
    public PerformanceReviewResponse create(@AuthenticationPrincipal UserDetails ud,
                                            @RequestBody PerformanceRequest req) {
        User reviewer = userRepo.findByEmail(ud.getUsername()).orElseThrow();
        User employee = userRepo.findByEmployeeId(req.getEmployeeId()).orElseGet(() -> {
            try {
                return userRepo.findById(Long.parseLong(req.getEmployeeId())).orElseThrow();
            } catch (NumberFormatException e) {
                throw new RuntimeException("Employee not found");
            }
        });
        com.hrms.service.SiteAccess.requireEmployee(employee, access.hrSite().getId());
        int count = 0; double sum = 0;
        if (req.getQualityScore() != null) { sum += req.getQualityScore(); count++; }
        if (req.getProductivityScore() != null) { sum += req.getProductivityScore(); count++; }
        if (req.getCommunicationScore() != null) { sum += req.getCommunicationScore(); count++; }
        if (req.getTeamworkScore() != null) { sum += req.getTeamworkScore(); count++; }
        if (req.getPunctualityScore() != null) { sum += req.getPunctualityScore(); count++; }
        Double overall = count > 0 ? Math.round((sum / count) * 100.0) / 100.0 : null;

        PerformanceReview r = PerformanceReview.builder()
            .employee(employee).reviewer(reviewer)
            .reviewPeriodStart(req.getReviewPeriodStart()).reviewPeriodEnd(req.getReviewPeriodEnd())
            .qualityScore(req.getQualityScore()).productivityScore(req.getProductivityScore())
            .communicationScore(req.getCommunicationScore()).teamworkScore(req.getTeamworkScore())
            .punctualityScore(req.getPunctualityScore()).overallScore(overall)
            .feedback(req.getFeedback()).goals(req.getGoals()).improvements(req.getImprovements())
            .build();
        return PerformanceReviewResponse.from(repo.save(r));
    }

    @HrRead
    @GetMapping("/{id}")
    public PerformanceReviewResponse getById(@PathVariable Long id) {
        return PerformanceReviewResponse.from(review(id));
    }

    private PerformanceReview review(Long id) {
        PerformanceReview review = repo.findById(id).orElseThrow();
        com.hrms.service.SiteAccess.requireEmployee(review.getEmployee(), access.hrSite().getId());
        return review;
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable Long id) { repo.delete(review(id)); }

    @lombok.Data
    public static class PerformanceRequest {
        private String employeeId;
        private java.time.LocalDate reviewPeriodStart;
        private java.time.LocalDate reviewPeriodEnd;
        private Integer qualityScore;
        private Integer productivityScore;
        private Integer communicationScore;
        private Integer teamworkScore;
        private Integer punctualityScore;
        private String feedback;
        private String goals;
        private String improvements;
    }
}
