package com.exam.util;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.exam.entity.ExamAnswer;

/** 答卷评分策略快照。NULL 仅表示历史策略，不能将历史填空分数再次计入人工分。 */
public final class ManualReview {
    private ManualReview() {}

    public static boolean required(ExamAnswer answer) {
        if (answer.getManualReviewRequired() != null) return answer.getManualReviewRequired() == 1;
        return QuestionTypes.ESSAY.equalsIgnoreCase(answer.getQuestionTypeSnapshot())
                || QuestionTypes.TERM.equalsIgnoreCase(answer.getQuestionTypeSnapshot());
    }

    public static LambdaQueryWrapper<ExamAnswer> answers(Long recordId) {
        return new LambdaQueryWrapper<ExamAnswer>().eq(ExamAnswer::getRecordId, recordId)
                .and(w -> w.eq(ExamAnswer::getManualReviewRequired, 1)
                        .or(old -> old.isNull(ExamAnswer::getManualReviewRequired)
                                .in(ExamAnswer::getQuestionTypeSnapshot, QuestionTypes.ESSAY, QuestionTypes.TERM)));
    }
}
