package com.foodview.account.security;

import java.nio.charset.StandardCharsets;

public final class PasswordPolicy {
    public static final String REQUIREMENTS = "密码长度须为 8 到 64 位，且 UTF-8 编码不超过 72 字节";

    private PasswordPolicy() {
    }

    public static boolean accepts(String value) {
        return value != null && !value.isBlank() && value.length() >= 8 && value.length() <= 64
                && value.getBytes(StandardCharsets.UTF_8).length <= 72;
    }
}
