package com.exam.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
/** 新增/编辑题目。knowledgePointIds 必填；选择题带 options。 */
public class QuestionSaveRequest {
    private Long id;
    private Long categoryId;
    private Long primaryKnowledgePointId;
    private String questionType;
    private String content;
    private String correctAnswer;
    private String analysis;
    private com.exam.util.QuestionExtras.CommandRule commandRule;
    private List<String> contentImageIds;
    private List<String> analysisImageIds;
    private Integer difficulty;
    private BigDecimal defaultScore;
    private String visibility;
    private List<OptionItem> options;
    private List<Long> knowledgePointIds;

    @Data
    public static class OptionItem {
        private String optionKey;
        private String optionContent;
        private List<String> imageIds;
        private Integer isCorrect;
        private Integer sortNo;
    }
}
