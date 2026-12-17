package com.hrms.repository;

import com.hrms.entity.TelegramAccountLink;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface TelegramAccountLinkRepository extends JpaRepository<TelegramAccountLink, Long> {
    @Query("select l.user.id from TelegramAccountLink l where l.telegramUserId = :telegramId and l.active = true")
    Optional<Long> owner(@Param("telegramId") Long telegramId);
    Optional<TelegramAccountLink> findByTelegramUserIdAndActiveTrue(Long telegramUserId);
    Optional<TelegramAccountLink> findByUserIdAndActiveTrue(Long userId);
    Optional<TelegramAccountLink> findByUserId(Long userId);
    void deleteByUserId(Long userId);
}
