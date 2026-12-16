package com.hrms.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.telegram")
@Getter
@Setter
public class AppTelegramProperties {
    private String botToken = "";
    private String botUsername = "hrms_attendance_bot";
    private String webhookSecret = "";
    private long linkTtlSeconds = 300;
    private long initDataMaxAgeSeconds = 300;

    @Override
    public String toString() {
        return "AppTelegramProperties{botToken=[REDACTED], botUsername='" + botUsername
            + "', webhookSecret=[REDACTED], linkTtlSeconds=" + linkTtlSeconds
            + ", initDataMaxAgeSeconds=" + initDataMaxAgeSeconds + "}";
    }
}
