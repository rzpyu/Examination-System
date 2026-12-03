package com.exam.dto;

import lombok.Data;
import javax.validation.constraints.*;

/** Public registration never accepts an authority/role supplied by the caller. */
@Data
public class RegisterRequest {
    @NotBlank @Pattern(regexp="[A-Za-z0-9_.-]{3,50}", message="用户名须为3至50位字母、数字或_.-")
    private String username;
    @NotBlank @Size(min=8, max=72, message="密码长度须为8至72位")
    private String password;
    @NotBlank @Size(max=50) private String realName;
    @NotBlank @Size(max=50) private String studentNo;
    @Size(max=100) private String department;
    @Size(max=100) private String className;
    @NotNull private Long classId;
    @NotBlank @Pattern(regexp="1[3-9][0-9]{9}",message="请输入有效的11位手机号") private String phone;
    @Email @Size(max=100) private String email;
}
