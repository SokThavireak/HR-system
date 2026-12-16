package com.hrms.repository;

import com.hrms.entity.Worksite;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface WorksiteRepository extends JpaRepository<Worksite, Long> {
    Optional<Worksite> findByNameIgnoreCase(String name);
    boolean existsByNameIgnoreCase(String name);
    List<Worksite> findAllByOrderByNameAsc();
    List<Worksite> findByActiveTrueOrderByNameAsc();
}
