package com.hrms.controller;

import com.hrms.entity.User;
import com.hrms.repository.UserRepository;
import com.hrms.service.TelegramService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/employee/telegram")
@RequiredArgsConstructor
public class EmployeeTelegramController {

    private final TelegramService telegramService;
    private final UserRepository userRepo;

    private User currentUser(UserDetails ud) {
        return userRepo.findByEmail(ud.getUsername()).orElseThrow();
    }

    @PostMapping("/link-token")
    public ResponseEntity<Map<String, Object>> createLinkToken(@AuthenticationPrincipal UserDetails ud) {
        return ResponseEntity.ok(telegramService.generateLinkToken(currentUser(ud).getId()));
    }

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getStatus(@AuthenticationPrincipal UserDetails ud) {
        return ResponseEntity.ok(telegramService.getLinkStatus(currentUser(ud).getId()));
    }

    @DeleteMapping("/link")
    public ResponseEntity<Map<String, Object>> unlink(@AuthenticationPrincipal UserDetails ud) {
        telegramService.unlinkTelegram(currentUser(ud).getId());
        return ResponseEntity.ok(Map.of("linked", false, "message", "Telegram account unlinked"));
    }

    public record PreferenceRequest(Boolean remindersEnabled) {}

    @PutMapping("/preferences")
    public ResponseEntity<Map<String, Object>> updatePreferences(
            @AuthenticationPrincipal UserDetails ud,
            @RequestBody PreferenceRequest req) {
        boolean enabled = req != null && Boolean.TRUE.equals(req.remindersEnabled());
        User user = currentUser(ud);
        user.setTelegramRemindersEnabled(enabled);
        userRepo.save(user);
        return ResponseEntity.ok(Map.of("remindersEnabled", enabled));
    }
}
