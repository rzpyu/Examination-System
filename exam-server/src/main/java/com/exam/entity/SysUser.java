package com.exam.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_user")
/** 登录账号表 sys_user。role：ADMIN / TEACHER / STUDENT。密码为 BCrypt，不是明文。 */
public class SysUser {
    @TableId(type = IdType.AUTO)
    private Long id;
    @com.baomidou.mybatisplus.annotation.TableField(exist=false) private boolean retired;
    @com.baomidou.mybatisplus.annotation.TableField(exist=false) private boolean deleted;
    private String username;
    private String password;
    private String realName;
    private String role;
    private Integer status;
    @com.baomidou.mybatisplus.annotation.TableField(exist=false) private Long classId;
    @com.baomidou.mybatisplus.annotation.TableField(exist=false) private String className;
    @com.baomidou.mybatisplus.annotation.TableField(exist=false) private String studentNo;
    @com.baomidou.mybatisplus.annotation.TableField(exist=false) private String phone;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
