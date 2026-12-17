package com.hrms.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class TelegramLoginLimiter {
    private final Clock clock;
    private final Map<Long, Integer> attempts = new HashMap<>();
    private long window;

    // Per-instance limit keyed only by the signed Telegram identity.
    synchronized void check(long telegramId) {
        long current = clock.instant().getEpochSecond() / 60;
        if (window != current) {
            attempts.clear();
            window = current;
        }
        if (attempts.merge(telegramId, 1, Integer::sum) > 5)
            throw new TooManyAttempts();
    }

    public static class TooManyAttempts extends RuntimeException {}
}
