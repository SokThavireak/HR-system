package com.hrms.repository;

import com.hrms.entity.OvertimeRequest;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import java.util.List;
import java.util.Optional;

public interface OvertimeRequestRepository extends JpaRepository<OvertimeRequest, Long> {
    List<OvertimeRequest> findByEmployeeIdOrderBySubmittedAtDesc(Long employeeId);
    List<OvertimeRequest> findByWorksiteIdOrderBySubmittedAtDesc(Long worksiteId);

    Optional<OvertimeRequest> findFirstByEmployeeIdAndWorkdayOrderByRevisionNumberDescIdDesc(
        Long employee, java.time.LocalDate day);
    Optional<OvertimeRequest> findFirstByEmployeeIdAndWorkdayAndStatusIn(
        Long employee, java.time.LocalDate day, List<OvertimeRequest.Status> statuses);
    List<OvertimeRequest> findByEmployeeIdAndWorksiteIdAndWorkdayBetween(
        Long employee, Long site, java.time.LocalDate start, java.time.LocalDate end);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<OvertimeRequest> findByIdAndWorksiteId(Long id, Long worksiteId);
}
