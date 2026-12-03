package com.exam.util;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * 客观题自动评分。
 * 单选/判断：忽略大小写全等；多选：选项排序后比较。
 * 填空题（FILL）/简答题（ESSAY）/关键词解释题（TERM）不算客观题，走人工阅卷。
 */
public final class ScoreCalculator {
    private ScoreCalculator() {
    }

    /** 主观题需要教师人工阅卷，判断逻辑统一放在 QuestionTypes。 */
    public static boolean isSubjective(String type) {
        return QuestionTypes.isSubjective(type);
    }

    /** 客观题是否答对。空答案视为错。 */
    public static boolean match(String type, String studentAnswer, String correctAnswer) {
        if (isSubjective(type)) throw new IllegalArgumentException("本题需人工阅卷，不能自动判分");
        if ("COMMAND".equals(type)) return QuestionExtras.matchCommand(studentAnswer,correctAnswer,null);
        if (studentAnswer == null || studentAnswer.trim().isEmpty()) {
            return false;
        }
        String student = studentAnswer.trim();
        String correct = correctAnswer == null ? "" : correctAnswer.trim();
        if ("MULTIPLE".equalsIgnoreCase(type)) {
            return normalizeMulti(student).equals(normalizeMulti(correct));
        }
        return student.equalsIgnoreCase(correct);
    }

    private static String normalizeMulti(String raw) {
        return Arrays.stream(raw.split("[,，;；\\s]+"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(String::toUpperCase)
                .sorted()
                .collect(Collectors.joining(","));
    }
}
