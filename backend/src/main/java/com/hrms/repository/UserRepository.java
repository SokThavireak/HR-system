package com.hrms.repository;

import com.hrms.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    @Query("select u from User u join u.roles r where u.worksite.id = :site and size(u.roles) = 1 "
        + "and r.name = :role and (lower(u.firstName) like :term or lower(u.lastName) like :term or lower(u.email) like :term)")
    Page<User> employees(@Param("site") Long site, @Param("role") com.hrms.entity.Role.RoleName role,
                         @Param("term") String term, Pageable page);

    boolean existsByRoles_Name(com.hrms.entity.Role.RoleName role);

    @EntityGraph(attributePaths = {"roles", "worksite"})
    Optional<User> findByEmail(String email);
    boolean existsByEmail(String email);
    long countByWorksiteIdAndActiveTrueAndRoles_Name(Long site, com.hrms.entity.Role.RoleName role);
    Page<User> findByFirstNameContainingIgnoreCaseOrLastNameContainingIgnoreCaseOrEmailContainingIgnoreCase(
        String first, String last, String email, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);

    List<User> findByWorksiteIsNullOrderByCreatedAtDesc();

    Page<User> findByWorksiteId(Long worksiteId, Pageable pageable);

    @Query("SELECT MAX(u.employeeId) FROM User u WHERE u.employeeId IS NOT NULL AND u.employeeId < '800000'")
    String findMaxEmployeeId();

    Optional<User> findByEmployeeId(String employeeId);

    boolean existsByEmployeeId(String employeeId);

    @Query("SELECT u.department as department, COUNT(u) as count FROM User u join u.roles r WHERE u.worksite.id = :site AND r.name = :role AND u.active = true AND u.department IS NOT NULL GROUP BY u.department ORDER BY count DESC")
    List<DeptCount> countByDepartment(@Param("site") Long site, @Param("role") com.hrms.entity.Role.RoleName role);

    interface DeptCount {
        String getDepartment();
        Long getCount();
    }
}
