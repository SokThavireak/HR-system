package com.hrms;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.entity.*;
import com.hrms.repository.*;
import com.hrms.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
@Transactional
class ShiftPromptReminderIntegrationTest {

    static final AtomicReference<Instant> NOW = new AtomicReference<>(Instant.parse("2026-12-25T00:45:00Z")); // 07:45 Phnom Penh (Friday)

    @TestConfiguration
    static class MutableClockConfig {
        @Bean @Primary
        Clock testClock() {
            return new Clock() {
                @Override public ZoneId getZone() { return ZoneOffset.UTC; }
                @Override public Clock withZone(ZoneId zone) { return this; }
                @Override public Instant instant() { return NOW.get(); }
            };
        }
    }

    @Autowired ShiftPromptReminderService promptService;
    @Autowired TelegramChatService chatService;
    @Autowired WorksiteRepository sites;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired ShiftTemplateRepository templates;
    @Autowired TelegramAccountLinkRepository links;
    @Autowired AttendanceRepository attendanceRepo;
    @Autowired ObjectMapper json;

    @MockBean TelegramBotApiClient botApiClient;

    @Test
    void sends15MinPreShiftPromptsOnlyOnWorkingDaysForOptedInStaffAndSupportsNewButtons() throws Exception {
        Worksite site = sites.save(Worksite.builder()
            .name("Prompt Site")
            .active(true)
            .latitude(11.55)
            .longitude(104.91)
            .timezone("Asia/Phnom_Penh")
            .geofenceRadiusMeters(100.0)
            .build());
        User hr = users.save(User.builder()
            .employeeId("970001")
            .email("hr.prompt@example.test")
            .password("unused")
            .firstName("HR")
            .lastName("Prompt")
            .worksite(site)
            .active(true)
            .roles(new HashSet<>(Set.of(roles.findByName(Role.RoleName.ROLE_HR_ADMIN).orElseThrow())))
            .build());

        // Mon-Fri 08:00-17:00 template (Saturday Dec 26 is day off!)
        ShiftTemplate tpl = new ShiftTemplate();
        tpl.setSiteId(site.getId());
        tpl.setName("Office Mon-Fri");
        tpl.setStartTime(LocalTime.of(8, 0));
        tpl.setEndTime(LocalTime.of(17, 0));
        tpl.setLunchStart(LocalTime.of(12, 0));
        tpl.setLunchEnd(LocalTime.of(13, 0));
        tpl.setWeekdays("12345");
        tpl.setHolidays("");
        tpl.setRegularRate(new java.math.BigDecimal("1.50"));
        tpl.setWeekendRate(new java.math.BigDecimal("2.00"));
        tpl.setHolidayRate(new java.math.BigDecimal("3.00"));
        tpl.setCreatedBy(hr.getId());
        tpl = templates.save(tpl);

        User optedIn = users.save(User.builder()
            .employeeId("970002")
            .email("emp.prompt@example.test")
            .password("unused")
            .firstName("Nora")
            .lastName("Prompt")
            .worksite(site)
            .shiftTemplateId(tpl.getId())
            .workStartTime(LocalTime.of(8, 0))
            .workEndTime(LocalTime.of(17, 0))
            .telegramRemindersEnabled(true)
            .telegramRemindersConsentAt(Instant.parse("2026-12-20T00:00:00Z"))
            .active(true)
            .roles(new HashSet<>(Set.of(roles.findByName(Role.RoleName.ROLE_EMPLOYEE).orElseThrow())))
            .build());

        User notOptedIn = users.save(User.builder()
            .employeeId("970003")
            .email("emp.noopt@example.test")
            .password("unused")
            .firstName("NoOpt")
            .lastName("Prompt")
            .worksite(site)
            .shiftTemplateId(tpl.getId())
            .workStartTime(LocalTime.of(8, 0))
            .workEndTime(LocalTime.of(17, 0))
            .active(true)
            .roles(new HashSet<>(Set.of(roles.findByName(Role.RoleName.ROLE_EMPLOYEE).orElseThrow())))
            .build());

        links.save(TelegramAccountLink.builder()
            .user(optedIn).telegramUserId(970002L)
            .linkedAt(Instant.parse("2026-12-20T00:00:00Z")).active(true).build());
        links.save(TelegramAccountLink.builder()
            .user(notOptedIn).telegramUserId(970003L)
            .linkedAt(Instant.parse("2026-12-20T00:00:00Z")).active(true).build());

        // 1) Friday Dec 25 at 07:45 local (00:45Z) -> 15 min before 08:00 check-in -> sends ONCE to optedIn ONLY!
        NOW.set(Instant.parse("2026-12-25T00:45:00Z"));
        var run1 = promptService.processDuePrompts();
        assertThat(run1.checkInSent()).isEqualTo(1);
        assertThat(run1.checkOutSent()).isEqualTo(0);
        verify(botApiClient, times(1)).sendPrivateReply(eq(970002L), any());
        verify(botApiClient, never()).sendPrivateReply(eq(970003L), any());

        // Repeat poll 1 minute later -> deduplicated (0 sent)
        NOW.set(Instant.parse("2026-12-25T00:46:00Z"));
        assertThat(promptService.processDuePrompts().checkInSent()).isEqualTo(0);

        // 2) Employee clocks in -> at 16:45 local (09:45Z, 15 min before 17:00) -> check-out prompt sent ONCE!
        attendanceRepo.save(Attendance.builder()
            .user(optedIn).date(LocalDate.of(2026, 12, 25))
            .clockInTime(LocalDateTime.of(2026, 12, 25, 8, 0))
            .checkInWorksiteId(site.getId())
            .status(Attendance.AttendanceStatus.PRESENT).build());
        NOW.set(Instant.parse("2026-12-25T09:45:00Z"));
        var run2 = promptService.processDuePrompts();
        assertThat(run2.checkOutSent()).isEqualTo(1);
        verify(botApiClient, times(2)).sendPrivateReply(eq(970002L), any());

        // 3) Saturday Dec 26 at 07:45 local (00:45Z) -> Rest day (not in weekdays 12345) -> 0 sent!
        NOW.set(Instant.parse("2026-12-26T00:45:00Z"));
        var run3 = promptService.processDuePrompts();
        assertThat(run3.checkInSent()).isEqualTo(0);
        assertThat(run3.checkOutSent()).isEqualTo(0);

        // 4) New Telegram bot UX buttons: "📅 My Schedule" and "🔔 Reminders" toggle
        long epoch = NOW.get().getEpochSecond();
        var schedMsg = json.readTree("""
            {"message_id":101,"date":%d,"text":"📅 My Schedule"}
            """.formatted(epoch));
        var schedReply = chatService.handle(970002L, schedMsg, false);
        assertThat(schedReply.text()).contains("Prompt Site", "08:00", "17:00", "ON");

        var toggleOff = json.readTree("""
            {"message_id":102,"date":%d,"text":"🔔 Reminders"}
            """.formatted(epoch));
        var offReply = chatService.handle(970002L, toggleOff, false);
        assertThat(offReply.text()).contains("turned OFF");
        assertThat(users.findById(optedIn.getId()).orElseThrow().getTelegramRemindersEnabled()).isFalse();
    }
}
