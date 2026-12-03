import test from 'node:test'
import assert from 'node:assert/strict'
import { createQuestionDrafts, questionSnapshot, questionTemplate } from '../src/utils/questionDrafts.js'
import { QUESTION_TYPES } from '../src/utils/questionTypes.js'

const initial=()=>questionTemplate('SINGLE',{categoryId:1,primaryKnowledgePointId:2})
test('all six templates have type-specific fields and separate nested arrays',()=>{
  for(const {v} of QUESTION_TYPES){const a=questionTemplate(v),b=questionTemplate(v);assert.equal(a.questionType,v);assert.notEqual(a.options,b.options);assert.equal(a.content,'')}
  assert.deepEqual(questionTemplate('JUDGE').options.map(x=>x.optionKey),['对','错'])
  assert.equal(questionTemplate('MULTIPLE').options.length,4)
  for(const t of ['FILL','ESSAY','TERM'])assert.deepEqual(questionTemplate(t).options,[])
  assert.throws(()=>questionTemplate('SQL'))
})
test('clean defaults switch directly; dirty content blocks activation',()=>{
  const b=createQuestionDrafts(initial());let f=b.get('SINGLE');assert.equal(b.dirty(f),false)
  f=b.activate('JUDGE',f);f.content='未保存';assert.equal(b.activate('FILL',f),false);assert.equal(b.active,'JUDGE');assert.equal(f.content,'未保存')
})
test('every editable field participates in dirty checking',()=>{
  const changes={content:'题干',analysis:'解析',categoryId:3,primaryKnowledgePointId:4,correctAnswer:'标准答案',difficulty:3,defaultScore:8,visibility:'PRIVATE'}
  for(const [key,value] of Object.entries(changes)){const f=questionTemplate('FILL');const b=createQuestionDrafts(f);f[key]=value;assert.equal(b.dirty(f),true,key)}
  const f=initial(),b=createQuestionDrafts(f);f.options[0].isCorrect=1;assert.equal(b.dirty(f),true)
})
test('all types retain independent saved content including answers and metadata',()=>{
  const b=createQuestionDrafts(initial());let f=initial()
  for(const {v} of QUESTION_TYPES){f=b.activate(v,f);f.content=v;f.analysis='解析'+v;f.defaultScore=7;f.categoryId=99;f.primaryKnowledgePointId=100;f.correctAnswer='答案'+v;if(f.options.length)f.options[0].optionContent='选项'+v;b.save(f)}
  for(const {v} of QUESTION_TYPES){f=b.activate(v,f);assert.equal(f.content,v);assert.equal(f.analysis,'解析'+v);assert.equal(f.categoryId,99);assert.equal(f.defaultScore,7);assert.equal(f.correctAnswer,['SINGLE','MULTIPLE','JUDGE'].includes(v)?'':'答案'+v)}
})
test('returned data and saved arrays cannot alias each other',()=>{
  const b=createQuestionDrafts(initial()),f=initial();f.options[0].optionContent='已保存';b.save(f);f.options[0].optionContent='未保存';assert.equal(b.get('SINGLE').options[0].optionContent,'已保存');const g=b.get('SINGLE');g.options.pop();assert.equal(b.get('SINGLE').options.length,4)
})
test('discard restores only current type baseline, including a fresh template',()=>{
  const b=createQuestionDrafts(initial());let f=initial();f.content='单选保存';b.save(f);f=b.activate('JUDGE',f);f.content='丢弃';f=b.discard();assert.equal(f.content,'');assert.equal(b.dirty(f),false);f=b.activate('SINGLE',f);assert.equal(f.content,'单选保存')
})
test('failed browser persistence leaves draft dirty and blocks switching',()=>{
  const b=createQuestionDrafts(initial()),f=initial();f.content='保留';assert.throws(()=>b.save(f,()=>{throw Error('QuotaExceeded')}));assert.equal(b.dirty(f),true);assert.equal(b.activate('FILL',f),false);assert.equal(b.get('SINGLE').content,'')
})
test('persisted incomplete drafts restore on reload without formal API validation',()=>{
  const b=createQuestionDrafts(initial()),f=initial();f.content='尚未填完';let raw;b.save(f,x=>raw=x);const c=createQuestionDrafts(initial());assert.equal(c.restore(raw),true);assert.equal(c.get(c.active).content,'尚未填完');assert.equal(c.dirty(c.get(c.active)),false)
})
test('changed server content never silently restores stale drafts; explicit recovery works',()=>{
  const b=createQuestionDrafts(initial()),f=initial();f.content='旧草稿';let raw;b.save(f,x=>raw=x);const c=createQuestionDrafts({...initial(),content:'服务器新题干'});assert.equal(c.restore(raw),false);assert.equal(c.get('SINGLE').content,'服务器新题干');assert.equal(c.restore(raw,true),true);assert.equal(c.get('SINGLE').content,'旧草稿')
})
test('invalid stored version/types fail atomically',()=>{
  const b=createQuestionDrafts(initial());let raw;b.save(initial(),x=>raw=x);const data=JSON.parse(raw);data.saved.SQL={questionType:'SQL'};assert.equal(b.restore(JSON.stringify(data)),false);assert.equal(b.active,'SINGLE');assert.equal(b.restore(JSON.stringify({...data,version:2})),false)
})
test('server-derived choice answers and option IDs do not create false dirty state',()=>{
  const f=initial();f.id=106;f.correctAnswer='A';f.options[0].id=300;const b=createQuestionDrafts(f);assert.equal(b.dirty({...f,correctAnswer:'',createdAt:'changed'}),false);assert.equal(questionSnapshot(f).id,undefined);assert.equal(questionSnapshot(f).options[0].id,undefined)
})
test('formal new submission clears only submitted type and retains other saved types',()=>{
  const b=createQuestionDrafts(initial());let f=initial();f.content='保留单选';b.save(f);f=b.activate('TERM',f);f.content='提交关键词';b.save(f);let raw;b.submitted(null,x=>raw=x);const c=createQuestionDrafts(initial());assert.equal(c.restore(raw),true);assert.equal(c.get('SINGLE').content,'保留单选');assert.equal(c.get('TERM').content,'')
})
test('formal existing submission rebases server content and retains other types',()=>{
  const b=createQuestionDrafts(initial());let f=initial();f.content='保留单选';b.save(f);f=b.activate('TERM',f);f.content='正式关键词';let raw;b.submitted(f,x=>raw=x);const c=createQuestionDrafts(f);assert.equal(c.restore(raw),true);assert.equal(c.get('SINGLE').content,'保留单选');assert.equal(c.get('TERM').content,'正式关键词')
})
test('command rule and all image slots participate in independent draft baselines',()=>{
  const b=createQuestionDrafts(initial());let f=b.activate('COMMAND',initial());f.content='列出文件';f.correctAnswer='ls -la';f.commandRule={mode:'EXACT',alternatives:['ls -al']};f.contentImageIds=['stem'];f.analysisImageIds=['analysis'];assert.equal(b.dirty(f),true);b.save(f);f.commandRule.alternatives.push('wrong');assert.deepEqual(b.get('COMMAND').commandRule.alternatives,['ls -al']);f=b.discard();let other=b.activate('SINGLE',f);other.options[0].imageIds=['option'];assert.equal(b.dirty(other),true);b.save(other);f=b.activate('COMMAND',other);assert.deepEqual(f.contentImageIds,['stem']);assert.equal(f.commandRule.mode,'EXACT');assert.equal(f.options.length,0)
})
