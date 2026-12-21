package com.hrms.repository;

import com.hrms.entity.ShiftTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;

public interface ShiftTemplateRepository extends JpaRepository<ShiftTemplate, Long> {
    List<ShiftTemplate> findBySiteIdOrderByIdDesc(Long siteId);
    Optional<ShiftTemplate> findByIdAndSiteId(Long id, Long siteId);
}
