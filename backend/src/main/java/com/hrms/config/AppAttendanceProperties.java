package com.hrms.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.attendance")
@Getter
@Setter
public class AppAttendanceProperties {
    private double maxDistanceMeters = 100.0;
    private double maxAccuracyMeters = 50.0;
    private long maxReadingAgeSeconds = 60;
    private long maxFutureSkewSeconds = 15;
}
