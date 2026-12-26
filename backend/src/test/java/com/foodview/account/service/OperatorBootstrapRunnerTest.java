package com.foodview.account.service;

import com.foodview.account.entity.AccountEntity;
import com.foodview.account.enums.AccountRole;
import com.foodview.account.mapper.AccountMapper;
import com.foodview.account.security.FoodviewSecurityProperties;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OperatorBootstrapRunnerTest {

    @Test
    void createsOperatorOnceWhenBootstrapEnvConfigured() {
        AccountMapper mapper = mock(AccountMapper.class);
        PasswordEncoder encoder = new BCryptPasswordEncoder();
        when(mapper.selectCount(any())).thenReturn(0L);

        FoodviewSecurityProperties props = new FoodviewSecurityProperties(
                null,
                null,
                null,
                new FoodviewSecurityProperties.Bootstrap("root_op", "InitOp#2026", "初始平台运营")
        );
        OperatorBootstrapRunner runner = new OperatorBootstrapRunner(props, mapper, encoder);

        runner.run(new DefaultApplicationArguments());

        ArgumentCaptor<AccountEntity> captor = ArgumentCaptor.forClass(AccountEntity.class);
        verify(mapper).insert(captor.capture());
        assertEquals(AccountRole.OPERATOR.name(), captor.getValue().getRole());
        assertEquals("root_op", captor.getValue().getUsername());
        assertTrue(captor.getValue().getMustChangePassword());
        assertTrue(encoder.matches("InitOp#2026", captor.getValue().getPasswordHash()));
    }

    @Test
    void rejectsOversizedBootstrapBeforeEncoding() {
        AccountMapper mapper = mock(AccountMapper.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        FoodviewSecurityProperties props = new FoodviewSecurityProperties(null, null, null,
                new FoodviewSecurityProperties.Bootstrap("operator", "餐".repeat(25), "运营"));
        new OperatorBootstrapRunner(props, mapper, encoder).run(new DefaultApplicationArguments());
        org.mockito.Mockito.verifyNoInteractions(mapper, encoder);
    }

    @Test
    void skipsWhenUnconfiguredOrAlreadyExists() {
        AccountMapper mapper = mock(AccountMapper.class);
        PasswordEncoder encoder = new BCryptPasswordEncoder();

        FoodviewSecurityProperties emptyProps = new FoodviewSecurityProperties(null, null, null, null);
        new OperatorBootstrapRunner(emptyProps, mapper, encoder).run(new DefaultApplicationArguments());
        verify(mapper, never()).insert(any(AccountEntity.class));

        when(mapper.selectCount(any())).thenReturn(1L);
        FoodviewSecurityProperties existingProps = new FoodviewSecurityProperties(
                null,
                null,
                null,
                new FoodviewSecurityProperties.Bootstrap("root_op", "InitOp#2026", "初始平台运营")
        );
        new OperatorBootstrapRunner(existingProps, mapper, encoder).run(new DefaultApplicationArguments());
        verify(mapper, never()).insert(any(AccountEntity.class));
    }
}
