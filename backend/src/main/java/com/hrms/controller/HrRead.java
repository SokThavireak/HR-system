package com.hrms.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

// Override the administrator-only controller rule only on existing read methods.
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@PreAuthorize("hasAnyRole('HR_ADMIN','SUPER_ADMIN','HR_VIEWER','SUPER_ADMIN_VIEWER')")
public @interface HrRead {}
