package com.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.config.AppTelegramProperties;
import com.hrms.service.TelegramChatService.Keyboard;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TelegramKeyboardTest {
    @Test
    void phoneAndChatChoicesHaveDistinctTelegramActions() {
        AppTelegramProperties config = new AppTelegramProperties();
        config.setMiniAppUrl("https://example.test//telegram");
        ObjectMapper json = new ObjectMapper();
        var bot = new TelegramBotApiClient(config, json);
        var prompt = json.valueToTree(bot.keyboard(Keyboard.LOCATION));
        assertThat(prompt.at("/keyboard/0/0/request_location").asBoolean()).isTrue();
        assertThat(prompt.at("/keyboard/1/0/text").asText()).isEqualTo("Phone GPS");
        assertThat(json.valueToTree(bot.keyboard(Keyboard.PHONE))
            .at("/inline_keyboard/0/0/web_app/url").asText()).isEqualTo("https://example.test/telegram");
        assertThat(json.valueToTree(bot.keyboard(Keyboard.LOGIN))
            .at("/inline_keyboard/0/0/url").asText()).isEqualTo("https://example.test/");
        assertThat(bot.keyboard(Keyboard.REMOVE)).containsEntry("remove_keyboard", true);
    }
}
