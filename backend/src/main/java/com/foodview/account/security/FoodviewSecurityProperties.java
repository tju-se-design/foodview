package com.foodview.account.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "foodview")
public record FoodviewSecurityProperties(
        Jwt jwt,
        WeChat wechat,
        DevLogin devLogin,
        Bootstrap bootstrap
) {
    public record Jwt(String secret, long expirationDays) {
        public long effectiveExpirationDays() {
            return expirationDays > 0 ? expirationDays : 7L;
        }
    }

    public record WeChat(String appId, String appSecret, String apiBaseUrl, boolean stubEnabled) {
    }

    public record DevLogin(boolean enabled) {
    }

    public record Bootstrap(String operatorUsername, String operatorPassword, String operatorNickname) {
    }
}
