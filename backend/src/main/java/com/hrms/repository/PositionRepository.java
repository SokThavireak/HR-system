package com.hrms.repository;

import com.hrms.entity.Position;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface PositionRepository extends JpaRepository<Position, Long> {
    Optional<Position> findByIdAndDepartment_WorksiteId(Long id, Long site);
    @org.springframework.data.jpa.repository.Query("select p from Position p where p.department.worksiteId = ?1 and (?2 is null or p.department.id = ?2)")
    Page<Position> atSite(Long site, Long departmentId, Pageable page);
    boolean existsByTitleAndDepartmentId(String title, Long departmentId);
    Optional<Position> findByTitleAndDepartmentId(String title, Long departmentId);
}
