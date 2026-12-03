/** 题型常量：与后端 Question.questionType 枚举值一致，所有页面统一从这里取。 */
export const QUESTION_TYPES = [
  { v: 'SINGLE', l: '单选' }, { v: 'MULTIPLE', l: '多选' }, { v: 'JUDGE', l: '判断' },
  { v: 'FILL', l: '填空' }, { v: 'ESSAY', l: '简答' }, { v: 'TERM', l: '关键词解释' }, { v: 'COMMAND', l: '命令考察' }
]
export const typeLabel = (v) => QUESTION_TYPES.find(t => t.v === v)?.l || v
/** 仅展示有可用题目的题型；顺序与组卷题型一致。 */
export const typeCountSummary = (counts = {}) => QUESTION_TYPES
  .filter(t => Number(counts?.[t.v]) > 0)
  .map(t => `${t.l}题${counts[t.v]}题`).join('、') || '暂无可用题目'
/** 主观题：需要教师阅卷（填空、简答、关键词解释）。 */
export const isSubjective = (v) => v === 'FILL' || v === 'ESSAY' || v === 'TERM'
/** 选择类题型：有选项列表。 */
export const isChoice = (v) => ['SINGLE', 'MULTIPLE', 'JUDGE'].includes(v)

/** 答卷使用保存的策略；NULL 的历史填空题仍保持原自动评分。 */
export const needsManualReview = (answer) => answer?.manualReviewRequired == null
  ? ['ESSAY', 'TERM'].includes(answer?.questionTypeSnapshot)
  : Number(answer.manualReviewRequired) === 1
