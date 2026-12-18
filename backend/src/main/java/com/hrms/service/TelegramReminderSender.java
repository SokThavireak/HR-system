package com.hrms.service;

/**
 * Abstraction for delivering private Telegram missed-checkout reminders.
 * Distinguishes confirmed delivery, confirmed failure, and unknown delivery
 * (e.g. network timeout after Telegram may have accepted the request).
 */
public interface TelegramReminderSender {

    enum Outcome {
        SENT,
        CONFIRMED_FAILURE,
        DELIVERY_UNKNOWN
    }

    record SendResult(
        Outcome outcome,
        Integer httpStatus,
        Long messageId,
        String sanitizedDetail
    ) {}

    SendResult sendMissedCheckoutReminder(Long chatId, String text, String statusWebAppUrl);
}
