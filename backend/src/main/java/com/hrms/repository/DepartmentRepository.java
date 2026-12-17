package com.hrms.repository;

import com.hrms.entity.Department;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface DepartmentRepository extends JpaRepository<Department, Long> {
    Optional<Department> findByName(String name);
    boolean existsByWorksiteIdAndName(Long site, String name);
    Optional<Department> findByIdAndWorksiteId(Long id, Long site);
    java.util.List<Department> findByWorksiteId(Long site);
    Page<Department> findByWorksiteIdAndNameContainingIgnoreCase(Long site, String name, Pageable pageable);
}
