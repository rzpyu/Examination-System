package com.exam.dto;
import lombok.Data;
import java.math.BigDecimal;
import java.util.*;
@Data public class RandomPaperRequest {
    private String paperName;
    private BigDecimal passScore;
    /** 可选目标总分；旧客户端未传时仍按题目分值合计。 */
    private BigDecimal totalScore;
    private List<TypeRule> types;
    private List<ChapterRule> chapters;
    /** 仅接收旧客户端参数，不再参与抽题，也不写入新组卷记录。 */
    @Deprecated
    @com.fasterxml.jackson.annotation.JsonProperty(access=com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY)
    private List<DifficultyRule> difficulties;
    @Data public static class TypeRule { private String questionType; private Integer count; private BigDecimal score; }
    @Data public static class ChapterRule { private Long chapterId; private Integer weight; private List<KnowledgeRule> knowledgePoints; }
    @Data public static class KnowledgeRule { private Long knowledgePointId; private Integer weight; }
    @Data public static class DifficultyRule { private Integer difficulty; private Integer weight; }
}
