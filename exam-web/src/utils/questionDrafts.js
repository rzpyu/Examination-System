import { QUESTION_TYPES, isChoice } from './questionTypes.js'

const types = new Set(QUESTION_TYPES.map(t => t.v))
const clone = value => JSON.parse(JSON.stringify(value))
const fields = ['categoryId', 'primaryKnowledgePointId', 'content', 'correctAnswer', 'analysis', 'difficulty', 'defaultScore', 'visibility', 'options', 'contentImageIds', 'analysisImageIds', 'commandRule']

export function questionTemplate(type, context = {}) {
  if (!types.has(type)) throw new Error('未知题型')
  const options = type === 'JUDGE'
    ? [{ optionKey: '对', optionContent: '对', isCorrect: 1 }, { optionKey: '错', optionContent: '错', isCorrect: 0 }]
    : isChoice(type) ? [...'ABCD'].map(optionKey => ({ optionKey, optionContent: '', isCorrect: 0 })) : []
  return { categoryId: context.categoryId ?? null, primaryKnowledgePointId: context.primaryKnowledgePointId ?? null,
    questionType: type, content: '', correctAnswer: '', analysis: '', difficulty: 1, defaultScore: 5,
    visibility: 'PUBLIC', options, contentImageIds:[], analysisImageIds:[], commandRule:{mode:'TRIM',alternatives:[]} }
}

// IDs, ownership and source metadata belong to the edited record, never to a type draft.
export function questionSnapshot(form) {
  const result = questionTemplate(form.questionType)
  for (const key of fields) if (form[key] !== undefined) result[key] = clone(form[key])
  result.options = isChoice(result.questionType) ? result.options.map(o => ({ optionKey: o.optionKey, optionContent: o.optionContent, isCorrect: o.isCorrect, imageIds:o.imageIds || [] })) : []
  if(result.questionType!=='COMMAND')result.commandRule={mode:'TRIM',alternatives:[]}
  if (isChoice(result.questionType)) result.correctAnswer = '' // The API derives it from options.
  return result
}

export function createQuestionDrafts(initial) {
  const original = questionSnapshot(initial)
  let base = JSON.stringify(original)
  const templates = Object.fromEntries([...types].map(type => [type, questionSnapshot(questionTemplate(type, original))]))
  let saved = { [original.questionType]: original }
  let active = original.questionType
  const get = type => clone(saved[type] || templates[type])
  const dirty = form => JSON.stringify(questionSnapshot(form)) !== JSON.stringify(get(active))
  function restore(raw, acceptChangedBase = false) {
    const data = JSON.parse(raw)
    if (data.version !== 1 || (!acceptChangedBase && data.base !== base) || !types.has(data.active) || !data.saved || typeof data.saved !== 'object') return false
    const next = {}
    for (const [type, value] of Object.entries(data.saved)) {
      if (!types.has(type) || value.questionType !== type) return false
      next[type] = questionSnapshot(value)
    }
    saved = { [original.questionType]: original, ...next }; active = data.active
    return true
  }
  return {
    get active() { return active }, get, dirty, restore,
    save(form, persist) {
      if (form.questionType !== active) throw new Error('题型不一致')
      const next = { ...saved, [active]: questionSnapshot(form) }
      // Persist before updating the clean baseline; storage failure must block switching.
      persist?.(JSON.stringify({ version: 1, base, active, saved: next }))
      saved = clone(next)
    },
    submitted(form, persist) {
      // A new-question submission starts a blank draft of that type next time.
      // Editing an existing record updates its baseline while retaining other types.
      const next = clone(saved)
      let nextBase = base
      if (form) { next[form.questionType] = questionSnapshot(form); nextBase = JSON.stringify(questionSnapshot(form)) }
      else delete next[active]
      const nextActive = form?.questionType || original.questionType
      persist?.(JSON.stringify({ version: 1, base: nextBase, active: nextActive, saved: next }))
      saved = next; base = nextBase; active = nextActive
    },
    activate(type, form) {
      if (!types.has(type) || dirty(form)) return false
      active = type
      return get(type)
    },
    discard() { return get(active) }
  }
}
