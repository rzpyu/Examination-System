import test from 'node:test'
import assert from 'node:assert/strict'
import { isSubjective, needsManualReview } from '../src/utils/questionTypes.js'

test('new fill, essay and term require teachers; command and choices remain objective', () => {
  for (const type of ['FILL', 'ESSAY', 'TERM']) assert.equal(isSubjective(type), true)
  for (const type of ['SINGLE', 'MULTIPLE', 'JUDGE', 'COMMAND']) assert.equal(isSubjective(type), false)
})
test('saved policy drives marking rather than current question type', () => {
  assert.equal(needsManualReview({ questionTypeSnapshot: 'FILL', manualReviewRequired: 1 }), true)
  assert.equal(needsManualReview({ questionTypeSnapshot: 'FILL', manualReviewRequired: 0 }), false)
  assert.equal(needsManualReview({ questionTypeSnapshot: 'FILL', manualReviewRequired: '1' }), true)
})
test('legacy fills keep historic objective score, legacy essays remain markable', () => {
  for (const type of ['FILL', 'COMMAND', 'SINGLE']) assert.equal(needsManualReview({ questionTypeSnapshot: type, manualReviewRequired: null }), false)
  for (const type of ['ESSAY', 'TERM']) assert.equal(needsManualReview({ questionTypeSnapshot: type }), true)
  assert.equal(needsManualReview(null), false)
})
