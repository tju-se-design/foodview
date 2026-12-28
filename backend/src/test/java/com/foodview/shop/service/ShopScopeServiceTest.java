package com.foodview.shop.service;

import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.sql.SQLException;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ShopScopeServiceTest {
    private final JdbcClient jdbc = mock(JdbcClient.class);
    private final ShopScopeService service = new ShopScopeService(jdbc);

    @Test
    void refusesBindingWithoutV3AndDoesNotHideOtherDatabaseFailures() {
        when(jdbc.sql(anyString()))
                .thenThrow(new BadSqlGrammarException("scope", "", new SQLException("missing", "42S02", 1146)))
                .thenThrow(new BadSqlGrammarException("scope", "", new SQLException("unknown column", "42S22", 1054)));
        assertEquals(ErrorCode.NOT_IMPLEMENTED,
                assertThrows(BizException.class, () -> service.requireBinding(1L, null)).getErrorCode());
        assertThrows(BadSqlGrammarException.class, () -> service.requireBinding(1L, 2L));
    }

    @Test
    @SuppressWarnings("unchecked")
    void requiresAnExistingCanteenAndAnActiveStallInThatCanteen() {
        JdbcClient.StatementSpec query = mock(JdbcClient.StatementSpec.class);
        JdbcClient.MappedQuerySpec<Long> result = mock(JdbcClient.MappedQuerySpec.class);
        when(jdbc.sql(anyString())).thenReturn(query);
        when(query.param(1L)).thenReturn(query);
        when(query.params(1L, 2L)).thenReturn(query);
        when(query.query(Long.class)).thenReturn(result);
        when(result.optional()).thenReturn(Optional.of(1L), Optional.of(2L), Optional.empty());
        service.requireBinding(1L, null);
        service.requireBinding(1L, 2L);
        assertEquals(ErrorCode.INVALID_PARAM,
                assertThrows(BizException.class, () -> service.requireBinding(1L, 2L)).getErrorCode());
    }
}
