package com.exam.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;

@Data
/** 登录请求体。 */
public class LoginRequest {
    @NotBlank(message = "请输入用户名、学号或姓名")
    @javax.validation.constraints.Size(max=50,message="登录账号或姓名不能超过50位")
    private String username;
    @NotBlank(message = "请输入密码")
    @javax.validation.constraints.Size(max=72,message="密码不能超过72位")
    private String password;
}
