package com.hrms.repository;

import com.hrms.entity.ShiftPromptDelivery;
import com.hrms.entity.ShiftPromptDelivery.PromptType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;

public interface ShiftPromptDeliveryRepository extends JpaRepository<ShiftPromptDelivery, Long> {
    boolean existsByUserIdAndWorkdayAndPromptType(Long userId, LocalDate workday, PromptType promptType);
}
