package com.exam.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_oper_log")
/** 操作日志 sys_oper_log。 */
public class SysOperLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String username;
    private String clientIp;
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String clientRegion;
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String clientRegionType;
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String clientRegionNote;
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String clientIsp;
    private String operation;
    private String detail;
    private LocalDateTime createdAt;
}
