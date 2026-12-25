package com.foodview.account.service;

/**
 * 微信开放平台 jscode2session 客户端抽象，便于生产 HTTP 调用与本地/测试 Stub 切换。
 */
public interface WeChatAuthClient {

    String exchangeOpenid(String code);
}
