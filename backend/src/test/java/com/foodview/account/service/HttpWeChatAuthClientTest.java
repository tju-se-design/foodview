package com.foodview.account.service;

import com.foodview.account.security.FoodviewSecurityProperties;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class HttpWeChatAuthClientTest {

    @Test
    void rejectsMissingWeChatConfiguration() {
        HttpWeChatAuthClient noProps = new HttpWeChatAuthClient(
                new FoodviewSecurityProperties(null, null, null, null));
        assertEquals(ErrorCode.WECHAT_LOGIN_FAILED,
                assertThrows(BizException.class, () -> noProps.exchangeOpenid("code1")).getErrorCode());

        HttpWeChatAuthClient blankSecret = new HttpWeChatAuthClient(
                new FoodviewSecurityProperties(null,
                        new FoodviewSecurityProperties.WeChat("wx_app", "  ", "", false), null, null));
        assertEquals(ErrorCode.WECHAT_LOGIN_FAILED,
                assertThrows(BizException.class, () -> blankSecret.exchangeOpenid("code1")).getErrorCode());
    }

    @Test
    void exchangesOpenidAndHandlesWeChatErrorsAndHttpFailures() {
        FoodviewSecurityProperties.WeChat props =
                new FoodviewSecurityProperties.WeChat("wx_app_1", "wx_secret_1", "https://api.weixin.qq.com", false);

        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.weixin.qq.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        HttpWeChatAuthClient client = new HttpWeChatAuthClient(props, builder.build());

        // 1. 先注册全部 4 组预期再依次触发请求
        server.expect(requestTo("https://api.weixin.qq.com/sns/jscode2session?appid=wx_app_1&secret=wx_secret_1&js_code=ok_code&grant_type=authorization_code"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"openid\":\"wx_openid_999\",\"session_key\":\"k\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.weixin.qq.com/sns/jscode2session?appid=wx_app_1&secret=wx_secret_1&js_code=bad_code&grant_type=authorization_code"))
                .andRespond(withSuccess("{\"errcode\":40029,\"errmsg\":\"invalid code\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.weixin.qq.com/sns/jscode2session?appid=wx_app_1&secret=wx_secret_1&js_code=blank_code&grant_type=authorization_code"))
                .andRespond(withSuccess("{\"openid\":\"   \"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.weixin.qq.com/sns/jscode2session?appid=wx_app_1&secret=wx_secret_1&js_code=err_500&grant_type=authorization_code"))
                .andRespond(withServerError());

        assertEquals("wx_openid_999", client.exchangeOpenid("ok_code"));
        assertEquals(ErrorCode.WECHAT_LOGIN_FAILED,
                assertThrows(BizException.class, () -> client.exchangeOpenid("bad_code")).getErrorCode());
        assertEquals(ErrorCode.WECHAT_LOGIN_FAILED,
                assertThrows(BizException.class, () -> client.exchangeOpenid("blank_code")).getErrorCode());
        assertEquals(ErrorCode.WECHAT_LOGIN_FAILED,
                assertThrows(BizException.class, () -> client.exchangeOpenid("err_500")).getErrorCode());

        server.verify();
    }
}
