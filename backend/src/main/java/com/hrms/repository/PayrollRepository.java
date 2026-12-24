package com.hrms.repository;

import com.hrms.entity.Payroll;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.time.LocalDate;
import java.util.Optional;

public interface PayrollRepository extends JpaRepository<Payroll, Long> {
    boolean existsByUserIdAndPayPeriodStartLessThanEqualAndPayPeriodEndGreaterThanEqual(
        Long userId, LocalDate end, LocalDate start);

    @Query("SELECT p FROM Payroll p JOIN FETCH p.user WHERE p.user.worksite.id = :site ORDER BY p.payPeriodEnd DESC")
    Page<Payroll> atSite(@Param("site") Long site, Pageable pageable);

    @Query("SELECT p FROM Payroll p JOIN FETCH p.user WHERE p.user.id = :userId ORDER BY p.payPeriodEnd DESC")
    List<Payroll> findByUserIdOrderByPayPeriodEndDesc(@Param("userId") Long userId);

    @Query("SELECT p FROM Payroll p JOIN FETCH p.user WHERE p.user.id = :userId AND p.payPeriodStart = :start AND p.payPeriodEnd = :end")
    Optional<Payroll> findByUserIdAndPayPeriodStartAndPayPeriodEnd(@Param("userId") Long userId, @Param("start") java.time.LocalDate start, @Param("end") java.time.LocalDate end);

    @Query("SELECT p FROM Payroll p JOIN FETCH p.user WHERE p.user.worksite.id = :site AND p.status = :status")
    List<Payroll> atSiteByStatus(@Param("site") Long site, @Param("status") Payroll.PayrollStatus status);

    @Query("SELECT p FROM Payroll p JOIN FETCH p.user WHERE p.id = :id")
    Optional<Payroll> findByIdWithUser(@Param("id") Long id);

    @Query("SELECT COALESCE(SUM(p.netSalary), 0) FROM Payroll p WHERE p.user.worksite.id = :site AND p.status = 'PAID'")
    java.math.BigDecimal sumPaidNet(@Param("site") Long site);

    @Query("SELECT p FROM Payroll p JOIN FETCH p.user u LEFT JOIN FETCH u.worksite "
        + "WHERE u.worksite.id = :site AND p.payPeriodEnd >= :from AND p.payPeriodStart <= :to "
        + "ORDER BY p.payPeriodEnd DESC, p.id DESC")
    List<Payroll> findForExportBySite(@Param("site") Long site, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("SELECT p FROM Payroll p JOIN FETCH p.user u LEFT JOIN FETCH u.worksite "
        + "WHERE p.payPeriodEnd >= :from AND p.payPeriodStart <= :to "
        + "ORDER BY p.payPeriodEnd DESC, p.id DESC")
    List<Payroll> findForExportAll(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
