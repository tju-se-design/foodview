package com.foodview.account.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.foodview.account.entity.AccountEntity;
import com.foodview.account.enums.AccountRole;
import com.foodview.account.enums.AccountStatus;
import com.foodview.account.enums.AccountType;
import com.foodview.account.mapper.AccountMapper;
import com.foodview.account.security.FoodviewSecurityProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 初始部署引导创建平台运营账号（FR-612 / UC-602）。
 * 仅当环境变量注入了非空用户名与 >= 8 位密码时执行，且幂等不重复写入。
 */
@Component
public class OperatorBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(OperatorBootstrapRunner.class);

    private final FoodviewSecurityProperties properties;
    private final AccountMapper accountMapper;
    private final PasswordEncoder passwordEncoder;

    public OperatorBootstrapRunner(
            FoodviewSecurityProperties properties,
            AccountMapper accountMapper,
            PasswordEncoder passwordEncoder
    ) {
        this.properties = properties;
        this.accountMapper = accountMapper;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(ApplicationArguments args) {
        FoodviewSecurityProperties.Bootstrap bootstrap = properties.bootstrap();
        if (bootstrap == null
                || bootstrap.operatorUsername() == null || bootstrap.operatorUsername().isBlank()
                || bootstrap.operatorPassword() == null || bootstrap.operatorPassword().isBlank()) {
            return;
        }
        String username = bootstrap.operatorUsername().trim();
        String password = bootstrap.operatorPassword();
        if (password.length() < 8) {
            log.warn("Skip bootstrap operator creation because BOOTSTRAP_OPERATOR_PASSWORD is shorter than 8 chars");
            return;
        }
        Long existing = accountMapper.selectCount(
                new LambdaQueryWrapper<AccountEntity>().eq(AccountEntity::getUsername, username)
        );
        if (existing != null && existing > 0) {
            return;
        }

        AccountEntity operator = new AccountEntity();
        operator.setAccountType(AccountType.INTERNAL.name());
        operator.setRole(AccountRole.OPERATOR.name());
        operator.setUsername(username);
        operator.setPasswordHash(passwordEncoder.encode(password));
        operator.setMustChangePassword(true);
        String nickname = (bootstrap.operatorNickname() == null || bootstrap.operatorNickname().isBlank())
                ? "平台运营"
                : bootstrap.operatorNickname().trim();
        operator.setNickname(nickname);
        operator.setStatus(AccountStatus.ACTIVE.name());
        try {
            accountMapper.insert(operator);
            log.info("Bootstrapped initial OPERATOR account: {}", username);
        } catch (DuplicateKeyException ignored) {
            log.info("Bootstrap OPERATOR account already exists: {}", username);
        }
    }
}
