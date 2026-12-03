package com.exam.dto;

import lombok.Data;
import javax.validation.constraints.*;

@Data
public class ExamEventRequest {
    @NotBlank @Size(max=64) private String eventId;
    @NotBlank @Pattern(regexp="SCREEN_SWITCH|SCREEN_LEAVE|SCREEN_RETURN") private String eventType;
    @Min(0) @Max(86400) private Integer hiddenSeconds;
    /** Save the latest answers in the same transaction before an event can force submission. */
    @Size(max=2000) private java.util.List<AnswerSaveRequest> answers;
}
