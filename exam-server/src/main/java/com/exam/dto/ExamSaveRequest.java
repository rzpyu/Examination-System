package com.exam.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
/** 创建/编辑考试任务：时间、时长、指定考生。 */
public class ExamSaveRequest {
    private Long id;
    private String examName;
    private Long paperId;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private Integer durationMinutes;
    private Integer allowSubmitMinutes;
    private Integer resultVisible;
    private Integer answerVisible;
    private Integer antiCheatEnabled;
    private Integer maxSwitchCount;
    private Integer switchGraceSeconds;
    private List<Long> studentIds; // 仅保留旧客户端反序列化，新建和编辑必须传班级
    private List<Long> classIds;
}
