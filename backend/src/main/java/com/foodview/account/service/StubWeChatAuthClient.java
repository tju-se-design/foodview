package com.foodview.account.service;

import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 仅在 dev profile 且显式开启 stub 时生效，用于无真实 AppSecret 的本地开发联调。
 */
@Component
@Profile("dev")
@ConditionalOnProperty(name = "foodview.wechat.stub-enabled", havingValue = "true")
public class StubWeChatAuthClient implements WeChatAuthClient {

    @Override
    public String exchangeOpenid(String code) {
        if ("fail".equalsIgnoreCase(code) || "error".equalsIgnoreCase(code)) {
            throw new BizException(ErrorCode.WECHAT_LOGIN_FAILED, "登录暂不可用");
        }
        return "dev_openid_" + code.trim();
    }
}
