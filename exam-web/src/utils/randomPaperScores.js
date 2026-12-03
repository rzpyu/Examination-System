import { QUESTION_TYPES, typeLabel } from './questionTypes.js'

const validAmount = (n, max, allowZero = false) => typeof n === 'number' && Number.isFinite(n)
  && (allowZero ? n >= 0 : n > 0) && n <= max && Math.abs(n * 100 - Math.round(n * 100)) < 1e-7

export function scoreSummary(types, target, pass) {
  const errors = [], seen = new Set()
  let count = 0, cents = 0
  for (const r of types) {
    if (!QUESTION_TYPES.some(t => t.v === r.questionType) || seen.has(r.questionType)) { errors.push('题型无效或重复'); continue }
    seen.add(r.questionType)
    if (!Number.isInteger(r.count) || r.count < 0 || r.count > 200) { errors.push(`${typeLabel(r.questionType)}数量须为0至200道`); continue }
    if (r.count === 0) continue
    count += r.count
    if (!validAmount(r.score, 9999)) { errors.push(`${typeLabel(r.questionType)}每题分值须大于0且不超过9999，最多两位小数`); continue }
    cents += r.count * Math.round(r.score * 100)
  }
  const total = cents / 100
  if (count < 1 || count > 200) errors.push('总题量须为1至200道')
  if (!validAmount(target, 999999.99)) errors.push('请填写有效的试卷总分（最多两位小数）')
  else if (cents !== Math.round(target * 100)) errors.push(`当前题目配分为${total}分，与试卷总分${target}分不一致，请调整各题型数量或每题分值`)
  if (!validAmount(pass, 999999.99, true) || pass > target) errors.push(`及格分须在0至试卷总分之间，最多两位小数`)
  return { count, total, errors }
}

/** 只有用户主动点击示例按钮才替换配分，不自动更改已填写的数据。 */
export function hundredPointExample() {
  return QUESTION_TYPES.map(t => ({ questionType: t.v,
    count: { SINGLE: 10, FILL: 10, ESSAY: 1 }[t.v] || 0,
    score: { SINGLE: 2, FILL: 5, ESSAY: 30 }[t.v] || 5 }))
}
