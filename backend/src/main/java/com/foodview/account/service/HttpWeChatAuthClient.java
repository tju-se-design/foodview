package com.foodview.account.service;

import com.foodview.account.security.FoodviewSecurityProperties;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;

@Component
@ConditionalOnProperty(name = "foodview.wechat.stub-enabled", havingValue = "false", matchIfMissing = true)
public class HttpWeChatAuthClient implements WeChatAuthClient {

    private static final Logger log = LoggerFactory.getLogger(HttpWeChatAuthClient.class);
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(5);

    private final RestClient restClient;
    private final FoodviewSecurityProperties.WeChat weChatProps;

    @Autowired
    public HttpWeChatAuthClient(FoodviewSecurityProperties properties) {
        this(properties.wechat(), defaultRestClient(properties.wechat()));
    }

    HttpWeChatAuthClient(FoodviewSecurityProperties.WeChat weChatProps, RestClient restClient) {
        this.weChatProps = weChatProps;
        this.restClient = restClient;
    }

    private static RestClient defaultRestClient(FoodviewSecurityProperties.WeChat weChatProps) {
        String baseUrl = (weChatProps == null || weChatProps.apiBaseUrl() == null || weChatProps.apiBaseUrl().isBlank())
                ? "https://api.weixin.qq.com"
                : weChatProps.apiBaseUrl();
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(CONNECT_TIMEOUT);
        requestFactory.setReadTimeout(READ_TIMEOUT);
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    @SuppressWarnings("unchecked")
    public String exchangeOpenid(String code) {
        if (weChatProps == null
                || weChatProps.appId() == null || weChatProps.appId().isBlank()
                || weChatProps.appSecret() == null || weChatProps.appSecret().isBlank()) {
            log.warn("WeChat appId or appSecret is not configured");
            throw new BizException(ErrorCode.WECHAT_LOGIN_FAILED, "微信登录服务未配置，请以访客身份浏览");
        }
        try {
            Map<String, Object> resp = restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/sns/jscode2session")
                            .queryParam("appid", weChatProps.appId())
                            .queryParam("secret", weChatProps.appSecret())
                            .queryParam("js_code", code)
                            .queryParam("grant_type", "authorization_code")
                            .build())
                    .retrieve()
                    .body(Map.class);
            if (resp == null || resp.get("openid") == null || resp.get("openid").toString().isBlank()) {
                log.warn("WeChat jscode2session failed: errcode={}", resp == null ? "null" : resp.get("errcode"));
                throw new BizException(ErrorCode.WECHAT_LOGIN_FAILED, "登录暂不可用");
            }
            return resp.get("openid").toString();
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            // 仅记录异常类名，严禁在日志中打印包含 appsecret 或 js_code 的 URL/异常详情
            log.warn("WeChat jscode2session request failed: {}", ex.getClass().getSimpleName());
            throw new BizException(ErrorCode.WECHAT_LOGIN_FAILED, "登录暂不可用");
        }
    }
}
