package com.hrms.controller;

import com.hrms.entity.ShiftTemplate;
import com.hrms.repository.ShiftTemplateRepository;
import com.hrms.service.SiteAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/admin/shift-templates")
@RequiredArgsConstructor
public class ShiftTemplateController {
    private final ShiftTemplateRepository templates;
    private final SiteAccess access;

    @GetMapping
    public List<ShiftTemplate> list() {
        return templates.findBySiteIdOrderByIdDesc(access.hrSite().getId());
    }

    @PostMapping
    public ShiftTemplate create(@RequestBody ShiftTemplate t) {
        t.setId(null);
        t.setSiteId(access.hrSite().getId());
        t.setCreatedBy(access.actor().getId());
        t.validate(t.getStartTime(), t.getEndTime());
        if (t.getName() == null || t.getName().isBlank() || t.getName().length() > 80
                || t.getCheckoutGrace() < 0 || t.getCheckoutGrace() > 240
                || t.getLateGrace() < 0 || t.getLateGrace() > 240 || t.getWeekdays() == null
                || !t.getWeekdays().matches("[1-7]{1,7}") || t.getHolidays() == null || t.getHolidays().length() > 4000)
            throw new IllegalArgumentException("Enter a name, working days and grace between 0 and 240 minutes");
        for (BigDecimal rate : new BigDecimal[]{t.getRegularRate(), t.getWeekendRate(), t.getHolidayRate()}) {
            if (rate == null || rate.signum() <= 0 || rate.scale() > 2 || rate.compareTo(BigDecimal.valueOf(100)) > 0)
                throw new IllegalArgumentException("Enter positive OT multipliers up to 100 with up to two decimals");
        }
        try {
            t.setHolidays(java.util.Arrays.stream(t.getHolidays().split(",")).map(String::strip)
                .filter(s -> !s.isEmpty()).map(LocalDate::parse).distinct().map(LocalDate::toString)
                .collect(Collectors.joining(",")));
        } catch (java.time.DateTimeException e) {
            throw new IllegalArgumentException("Use YYYY-MM-DD for each holiday");
        }
        return templates.save(t);
    }
}
