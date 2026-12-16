package com.hrms.config;

/** One fixed policy for all sites and clients in this release. */
public final class AppAttendanceProperties {
    private AppAttendanceProperties() {}
    public static final double RADIUS_METRES = 100.0;
    public static final long MAX_AGE_SECONDS = 60;
}
