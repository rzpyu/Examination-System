package com.exam.entity;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;
@Data @TableName("exam_event")
public class ExamEvent {
    @TableId(type=IdType.AUTO) private Long id;
    private Long recordId;
    private String eventId;
    private String eventType;
    private Integer hiddenSeconds;
    private Integer counted;
    private LocalDateTime createdAt;
}
