package com.hrms.repository;

import com.hrms.entity.TelegramDemoAccess;
import org.springframework.data.repository.Repository;
import java.util.Optional;

public interface TelegramDemoAccessRepository extends Repository<TelegramDemoAccess, Long> {
    Optional<TelegramDemoAccess> findByTelegramUserId(Long telegramUserId);
}
