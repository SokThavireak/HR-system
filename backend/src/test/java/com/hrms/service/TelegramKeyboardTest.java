package com.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.config.AppTelegramProperties;
import com.hrms.service.TelegramChatService.Keyboard;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TelegramKeyboardTest {
    @Test
    void limitIsScopedToTheVerifiedTelegramAccount() {
        var limiter = new TelegramLoginLimiter(java.time.Clock.fixed(java.time.Instant.EPOCH, java.time.ZoneOffset.UTC));
        for (int i = 0; i < 5; i++) limiter.check(1L);
        assertThatThrownBy(() -> limiter.check(1L)).isInstanceOf(TelegramLoginLimiter.TooManyAttempts.class);
        limiter.check(2L);
    }

    @Test
    void onlyLoginOpensTheMiniApp() {
        AppTelegramProperties config = new AppTelegramProperties();
        config.setMiniAppUrl("https://example.test//telegram");
        ObjectMapper json = new ObjectMapper();
        var bot = new TelegramBotApiClient(config, json);
        var live = json.valueToTree(bot.keyboard(Keyboard.LIVE));
        assertThat(live.toString()).doesNotContain("request_location", "web_app");
        assertThat(live.at("/keyboard/0/0/text").asText()).isEqualTo("Cancel");
        var prompt = json.valueToTree(bot.keyboard(Keyboard.LOCATION));
        assertThat(prompt.at("/keyboard/0/0/request_location").asBoolean()).isTrue();
        assertThat(prompt.at("/keyboard/1/0/text").asText()).isEqualTo("Cancel");
        assertThat(json.valueToTree(bot.keyboard(Keyboard.LOGIN))
            .at("/inline_keyboard/0/0/web_app/url").asText()).isEqualTo("https://example.test/telegram");
        for (Keyboard keyboard : java.util.List.of(Keyboard.MENU, Keyboard.LOCATION, Keyboard.REMOVE))
            assertThat(bot.keyboard(keyboard).toString()).doesNotContain("web_app", "https://");
        assertThat(bot.keyboard(Keyboard.REMOVE)).containsEntry("remove_keyboard", true);
    }
}
