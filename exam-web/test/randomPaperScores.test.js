import test from 'node:test'
import assert from 'node:assert/strict'
import { scoreSummary, hundredPointExample } from '../src/utils/randomPaperScores.js'

test('100/70 example is exactly 21 questions and 100 points with all seven templates', () => {
  const rules = hundredPointExample(), summary = scoreSummary(rules, 100, 70)
  assert.equal(rules.length, 7)
  assert.deepEqual(summary, { count: 21, total: 100, errors: [] })
})
test('screenshot configuration reports 35 versus 100 and never changes passing 70', () => {
  const rules = hundredPointExample(); rules[0].score = 1; rules[3].score = 2; rules[4].score = 5
  const result = scoreSummary(rules, 100, 70)
  assert.equal(result.total, 35)
  assert.equal(result.errors.length, 1)
  assert.match(result.errors[0], /35分.*100分/)
})
test('zero-count types do not require a score and are absent from total', () => {
  const rules = hundredPointExample(); for (const r of rules) if (!r.count) r.score = undefined
  assert.deepEqual(scoreSummary(rules, 100, 70).errors, [])
})
test('integer cents avoid the 0.1 + 0.2 precision error', () => {
  assert.deepEqual(scoreSummary([{ questionType: 'SINGLE', count: 3, score: 0.1 }], 0.3, 0.2), { count: 3, total: 0.3, errors: [] })
})
test('invalid counts, decimals, pass score and cleared values are actionable', () => {
  for (const value of [undefined, NaN, -1, 0.5, 201]) assert(scoreSummary([{ questionType: 'SINGLE', count: value, score: 10 }], 100, 70).errors.length)
  for (const value of [undefined, 0, -1, 1.001]) assert(scoreSummary([{ questionType: 'SINGLE', count: 10, score: value }], 100, 70).errors.length)
  for (const value of [undefined, 0, 100.001]) assert(scoreSummary(hundredPointExample(), value, 70).errors.length)
  assert(scoreSummary(hundredPointExample(), 100, 101).errors.some(e => e.includes('及格分')))
})
test('creating an example never mutates a previous example', () => {
  const first = hundredPointExample(); first[0].score = 999
  assert.equal(hundredPointExample()[0].score, 2)
})
