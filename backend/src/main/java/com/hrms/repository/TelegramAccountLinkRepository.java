package com.hrms.repository;

import com.hrms.entity.TelegramAccountLink;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface TelegramAccountLinkRepository extends JpaRepository<TelegramAccountLink, Long> {
    Optional<TelegramAccountLink> findByTelegramUserIdAndActiveTrue(Long telegramUserId);
    Optional<TelegramAccountLink> findByUserIdAndActiveTrue(Long userId);
    Optional<TelegramAccountLink> findByUserId(Long userId);
    void deleteByUserId(Long userId);
}
