package com.foodview.dish.service;

import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class DishArchiveAccess {
    private final JdbcClient jdbc;

    public DishArchiveAccess(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void requireActive(long id) {
        check(id, "SELECT status FROM dish_archive WHERE id = ?");
    }

    // 与投撤票共用事务，同一档案的写入按顺序计数，避免与档案合并交错。
    public void lockActive(long id) {
        check(id, "SELECT status FROM dish_archive WHERE id = ? FOR UPDATE");
    }

    private void check(long id, String sql) {
        try {
            var status = jdbc.sql(sql).param(id).query(String.class).optional();
            if (!status.filter("ACTIVE"::equals).isPresent()) {
                throw new BizException(ErrorCode.DISH_NOT_FOUND);
            }
        } catch (BadSqlGrammarException ex) {
            if (ex.getSQLException().getErrorCode() == 1146) {
                throw new BizException(ErrorCode.NOT_IMPLEMENTED, "菜品档案尚未就绪");
            }
            throw ex;
        }
    }
}
