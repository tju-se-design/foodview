package com.foodview.common.api;

import org.springframework.http.HttpStatus;

/**
 * 统一错误码。httpStatus 负责 HTTP 协议语义，code 负责响应体业务码，
 * 通用码与 HTTP 状态同值，各业务域按 1xxx~5xxx 号段扩展。
 */
public enum ErrorCode {

    // 通用段
    INVALID_PARAM(HttpStatus.BAD_REQUEST, "参数不合法"),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "请先登录"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "无权限访问"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "资源不存在"),
    CONFLICT(HttpStatus.CONFLICT, "操作冲突"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "服务异常"),
    NOT_IMPLEMENTED(HttpStatus.NOT_IMPLEMENTED, "功能暂未启用"),

    // 1xxx 账号与权限域（P1）
    WECHAT_LOGIN_FAILED(1001, HttpStatus.BAD_GATEWAY, "登录暂不可用"),
    INVALID_CREDENTIALS(1002, HttpStatus.UNAUTHORIZED, "账号或密码错误"),
    ACCOUNT_DISABLED(1003, HttpStatus.FORBIDDEN, "账号已停用"),
    MUST_CHANGE_PASSWORD(1004, HttpStatus.FORBIDDEN, "首次登录请先修改密码"),
    USERNAME_ALREADY_EXISTS(1005, HttpStatus.CONFLICT, "用户名已存在"),
    DATA_SCOPE_FORBIDDEN(1006, HttpStatus.FORBIDDEN, "无权操作该范围的数据"),

    // 2xxx 菜品与档口域（P2）
    CANTEEN_NOT_FOUND(2001, HttpStatus.NOT_FOUND, "食堂不存在"),
    STALL_NOT_FOUND(2002, HttpStatus.NOT_FOUND, "档口不存在"),
    DISH_NOT_FOUND(2003, HttpStatus.NOT_FOUND, "菜品不存在或已下架"),
    STALL_DISH_DUPLICATE(2004, HttpStatus.CONFLICT, "该档口已关联此菜品档案"),
    INVALID_SUPPLY_TIME_RANGE(2005, HttpStatus.BAD_REQUEST, "限时供应须填写合法起止时间"),

    // 3xxx 结构化反馈域（P3）
    REVIEW_ALREADY_EXISTS_TODAY(3001, HttpStatus.CONFLICT, "今天已评价过该档口菜品"),

    // 4xxx 菜单共创域（P4）
    WANT_VOTE_ALREADY_EXISTS(4001, HttpStatus.CONFLICT, "已投过该菜品的想尝票"),
    PROPOSAL_NOT_APPROVED(4002, HttpStatus.CONFLICT, "新品建议尚未通过审核"),
    TRIAL_DURATION_INVALID(4003, HttpStatus.BAD_REQUEST, "试供时长须在 24 至 336 小时之间（含上下限）"),
    TRIAL_ALREADY_IN_PROGRESS(4004, HttpStatus.CONFLICT, "该档口菜品已有试供"),
    TRIAL_FEEDBACK_DUPLICATE(4005, HttpStatus.CONFLICT, "本次试供已反馈"),
    TRIAL_STATE_INVALID(4006, HttpStatus.CONFLICT, "当前不在可操作的试供期内");

    private final int code;
    private final HttpStatus httpStatus;
    private final String message;

    ErrorCode(HttpStatus httpStatus, String message) {
        this(httpStatus.value(), httpStatus, message);
    }

    ErrorCode(int code, HttpStatus httpStatus, String message) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.message = message;
    }

    public int code() {
        return code;
    }

    public HttpStatus httpStatus() {
        return httpStatus;
    }

    public String message() {
        return message;
    }
}
