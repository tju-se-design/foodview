package com.foodview.account.dto;

import jakarta.validation.constraints.NotBlank;

public record InternalLoginDTO(
        @NotBlank(message = "用户名不能为空") String username,
        @NotBlank(message = "密码不能为空") String password,
        ClientType clientType
) {
    public enum ClientType { H5, MP_WEIXIN }

    public InternalLoginDTO(String username, String password) {
        this(username, password, ClientType.H5);
    }

    public InternalLoginDTO {
        if (clientType == null) {
            clientType = ClientType.H5;
        }
    }
}
