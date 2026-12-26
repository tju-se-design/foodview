package com.foodview.account.security;

import com.foodview.account.controller.DevAuthController;
import com.foodview.account.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * 自动化验证 DevAuthController 的双门禁注册条件（@Profile("dev") + foodview.dev-login.enabled=true），
 * 确保 prod 环境与 dev 关闭开关时均不注册开发测试登录端点（TC-AUTH-06）。
 */
class DevAuthControllerConditionTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withBean(AuthService.class, () -> mock(AuthService.class))
            .withUserConfiguration(DevAuthController.class);

    @Test
    void registersDevAuthControllerOnlyWhenDevProfileAndFlagEnabled() {
        contextRunner
                .withPropertyValues("spring.profiles.active=dev", "foodview.dev-login.enabled=true")
                .run(ctx -> assertTrue(ctx.containsBean("devAuthController")));
    }

    @Test
    void excludesDevAuthControllerWhenFlagDisabledInDev() {
        contextRunner
                .withPropertyValues("spring.profiles.active=dev", "foodview.dev-login.enabled=false")
                .run(ctx -> assertFalse(ctx.containsBean("devAuthController")));
    }

    @Test
    void excludesDevAuthControllerInProdEvenIfFlagSetTrue() {
        contextRunner
                .withPropertyValues("spring.profiles.active=prod", "foodview.dev-login.enabled=true")
                .run(ctx -> assertFalse(ctx.containsBean("devAuthController")));
    }
}
