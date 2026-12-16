package com.hrms.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties(prefix = "app.jwt")
@Validated
public class AppJwtProperties {

    @NotBlank(message = "app.jwt.secret (APP_JWT_SECRET) is required and must not be blank")
    @Size(min = 32, message = "app.jwt.secret (APP_JWT_SECRET) must be at least 32 characters for HS256")
    private String secret;

    @NotNull(message = "app.jwt.expiration must not be null")
    @Min(value = 60000, message = "app.jwt.expiration must be at least 60000 ms")
    private Long expiration = 86400000L;

    public String getSecret() {
        return secret;
    }

    public void setSecret(String secret) {
        this.secret = secret;
    }

    public Long getExpiration() {
        return expiration;
    }

    public void setExpiration(Long expiration) {
        this.expiration = expiration;
    }

    @Override
    public String toString() {
        return "AppJwtProperties{secret=[REDACTED], expiration=" + expiration + "}";
    }
}
