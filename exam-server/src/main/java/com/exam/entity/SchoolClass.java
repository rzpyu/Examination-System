package com.exam.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("school_class")
public class SchoolClass {
    @TableId(type = IdType.AUTO) private Long id;
    private String className;
    private Long managedBy;
    private Integer status;
    private LocalDateTime createdAt;
}
