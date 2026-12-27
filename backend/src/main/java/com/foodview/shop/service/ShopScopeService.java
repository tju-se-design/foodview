package com.foodview.shop.service;

import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** 按 SDS §4.2.2 的 V3 结构核对归属。与账号创建共用事务，防止验证后档口被调走。 */
@Service
public class ShopScopeService {
    private final JdbcClient jdbc;

    public ShopScopeService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void requireBinding(long canteenId, Long stallId) {
        try {
            boolean found = stallId == null
                    ? jdbc.sql("SELECT id FROM canteen WHERE id = ? FOR SHARE")
                            .param(canteenId).query(Long.class).optional().isPresent()
                    : jdbc.sql("""
                            SELECT s.id FROM stall s JOIN canteen c ON c.id = s.canteen_id
                            WHERE c.id = ? AND s.id = ? AND s.status = 'ACTIVE' FOR SHARE
                            """).params(canteenId, stallId).query(Long.class).optional().isPresent();
            if (!found) {
                throw new BizException(ErrorCode.INVALID_PARAM, "食堂不存在，或档口不可用、归属不匹配");
            }
        } catch (BadSqlGrammarException ex) {
            if (ex.getSQLException().getErrorCode() == 1146) {
                throw new BizException(ErrorCode.NOT_IMPLEMENTED, "食堂档口数据尚未就绪，暂不能绑定");
            }
            throw ex;
        }
    }
}
