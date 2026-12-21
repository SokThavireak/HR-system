package com.hrms.repository;

import com.hrms.entity.Outing;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDate;
import java.util.*;

public interface OutingRepository extends JpaRepository<Outing,Long> {
    List<Outing> findBySiteIdOrderByIdDesc(Long site);
    List<Outing> findByUserIdOrderByIdDesc(Long user);
    List<Outing> findByUserIdAndSiteIdAndWorkday(Long user, Long site, LocalDate date);
    List<Outing> findByUserIdAndSiteIdAndWorkdayBetween(Long user, Long site, LocalDate start, LocalDate end);
    Optional<Outing> findByIdAndSiteId(Long id, Long site);
}
