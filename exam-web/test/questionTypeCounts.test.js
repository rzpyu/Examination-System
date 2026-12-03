import test from 'node:test'
import assert from 'node:assert/strict'
import { typeCountSummary } from '../src/utils/questionTypes.js'

test('knowledge summary displays the requested 1/2/7 breakdown', () => {
  assert.equal(typeCountSummary({ ESSAY: 7, FILL: 2, SINGLE: 1 }), '单选题1题、填空题2题、简答题7题')
})
test('seven types remain distinct and zero types are omitted', () => {
  assert.equal(typeCountSummary({ SINGLE: 0, MULTIPLE: 1, JUDGE: 2, TERM: 3, COMMAND: 4 }), '多选题1题、判断题2题、关键词解释题3题、命令考察题4题')
})
test('empty or legacy missing breakdown has a safe empty state', () => {
  for (const counts of [null, undefined, {}, { SINGLE: 0 }]) assert.equal(typeCountSummary(counts), '暂无可用题目')
})
