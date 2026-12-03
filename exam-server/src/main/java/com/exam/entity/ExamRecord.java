package com.exam.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("exam_record")
/** 一份答卷/成绩。recordStatus：ANSWERING / SUBMITTED / MARKING / FINISHED。 */
public class ExamRecord {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long examId;
    private Long paperId;
    private Long studentId;
    private String studentName;
    private String studentNo;
    private String studentPhone;
    private String studentClassName;
    private LocalDateTime startTime;
    private LocalDateTime submitTime;
    private LocalDateTime deadline;
    private LocalDateTime lastHeartbeatAt;
    private Integer switchCount;
    private BigDecimal objectiveScore;
    private BigDecimal subjectiveScore;
    private BigDecimal totalScore;
    private Integer passed;
    private String submitType;
    private String recordStatus;
}
