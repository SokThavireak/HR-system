package com.hrms.config;

/** One fixed policy for all sites and clients in this release. */
public final class AppAttendanceProperties {
    private AppAttendanceProperties() {}
    public static final double RADIUS_METRES = 100.0;
    public static final long MAX_AGE_SECONDS = 60;
    public static final String DEFAULT_TIMEZONE = "Asia/Phnom_Penh";
    public static final int DEFAULT_GRACE_MINUTES = 30;
    public static final int MAX_GRACE_MINUTES = 240;
    public static final long MAX_SHIFT_HOURS = 24;
    public static final long SCHEDULE_MATCH_EARLY_HOURS = 4;
}
