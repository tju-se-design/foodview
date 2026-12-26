package com.foodview.account.controller;

import com.foodview.account.security.CurrentUser;
import com.foodview.account.service.NotificationService;
import com.foodview.account.vo.NotificationPageVO;
import com.foodview.common.api.ApiResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public ApiResponse<NotificationPageVO> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Boolean isRead,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size
    ) {
        return ApiResponse.ok(notificationService.listMyNotifications(
                CurrentUser.accountId(jwt), CurrentUser.jti(jwt), isRead, page, size));
    }

    /**
     * 微信小程序 wx.request 不支持 HTTP PATCH，同时支持 POST（双端主调）与 PATCH（兼容保留）。
     */
    @RequestMapping(value = "/{id}/read", method = {RequestMethod.POST, RequestMethod.PATCH})
    public ApiResponse<Void> markRead(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Long id
    ) {
        notificationService.markRead(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), id);
        return ApiResponse.ok();
    }
}
