<template>
  <div>
    <div class="page-head"><div><h2>题库随机组卷</h2><p>优先按章节与知识点权重抽题，局部不足时在所选范围内自动补足同题型。生成后题目固定，同场考试使用同一张卷。</p></div><el-button @click="$router.push('/admin/papers')">返回试卷</el-button></div>
    <div class="card">
      <el-form inline><el-form-item label="试卷名称"><el-input v-model.trim="name" maxlength="200" /></el-form-item><el-form-item label="试卷总分"><el-input-number aria-label="试卷总分" v-model="targetScore" :min="0.01" :max="999999.99" :precision="2" /></el-form-item><el-form-item label="及格分"><el-input-number aria-label="及格分" v-model="passScore" :min="0" :max="999999.99" :precision="2" /></el-form-item><el-form-item label="题量 / 当前配分"><span role="status">{{ total }} 题 / {{ totalScore }} 分</span></el-form-item></el-form>
      <p>试卷总分须等于各题型“数量 × 每题分值”之和。及格分独立填写，不会随配分自动降低。</p>
      <el-alert v-for="error in summary.errors" :key="error" :title="error" type="warning" :closable="false" />
      <el-button @click="applyExample" :disabled="busy">填入100分示例（及格70分）</el-button><p>示例：单选10题 × 2分 ＋ 填空10题 × 5分 ＋ 简答1题 × 30分 ＝ 100分；点击后替换题型数量和分值，保留章节选择。</p>
      <h3>题型与分值</h3><div class="rule-grid"><div v-for="r in types" :key="r.questionType"><strong>{{ typeLabel(r.questionType) }}</strong><el-input-number :aria-label="typeLabel(r.questionType)+'数量'" v-model="r.count" :min="0" :max="200" size="small" />题 <el-input-number :aria-label="typeLabel(r.questionType)+'每题分值'" v-model="r.score" :min="0.01" :max="9999" :precision="2" size="small" />分/题</div></div>
      <h3>章节 → 知识点权重</h3><p>请勾选参与组卷的章节，仅修改权重不会自动选中。默认各章节、各知识点等权，题量充足时均衡分配；不足的配额会自动调配到已选范围中有余量的同题型。权重 0 表示不抽取。</p>
      <el-alert v-if="!chapters.length" title="请先在“题库管理 → 章节与知识点”建立章节及具体知识点，再添加题目。" type="warning" :closable="false" />
      <div v-for="c in chapters" :key="c.chapterId" class="chapter-rule">
        <div class="chapter-title"><el-checkbox v-model="c.selected">{{ c.name }}</el-checkbox><span>章节权重</span><el-input-number v-model="c.weight" :min="0" :max="1000" size="small" /><small>{{ c.questionCount }} 道可见题目</small></div>
        <div v-if="c.selected" class="knowledge-rules"><div v-for="k in c.knowledgePoints" :key="k.knowledgePointId"><div class="knowledge-info"><span>{{ k.name }}（{{ k.questionCount }}题）</span><small class="type-summary">（{{ typeCountSummary(k.questionTypeCounts) }}）</small></div><el-input-number :aria-label="k.name+'权重'" v-model="k.weight" :min="0" :max="1000" size="small" /></div></div>
      </div>
      <p>不限制题目难度。局部题量不足时自动从已选且权重大于0的章节、知识点补足同题型；仅所选范围同题型总量不足时阻止生成，不会重复抽题或改变题型数量。</p>
      <div class="actions"><el-button :loading="busy" @click="previewPlan">检查题量与分布</el-button><el-button type="primary" :loading="busy" @click="generate">生成并保存随机试卷</el-button></div>
      <template v-if="plan"><h3>题量检查：{{ plan.feasible ? '题库满足要求' : '存在题量缺口' }}</h3><el-alert v-for="s in plan.shortages" :key="s" :title="s" type="warning" :closable="false" /><el-alert v-for="(a,i) in plan.adjustments" :key="'adjust'+i" :title="a" type="info" :closable="false"/><el-table :data="plan.cells"><el-table-column prop="chapterName" label="章节"/><el-table-column prop="knowledgePointName" label="知识点"/><el-table-column label="题型"><template #default="{row}">{{ typeLabel(row.questionType) }}</template></el-table-column><el-table-column prop="required" label="实际抽取"/><el-table-column prop="available" label="可抽题数"/></el-table></template>
    </div>
  </div>
</template>
<script setup>
import { ElAlert, ElButton, ElCheckbox, ElForm, ElFormItem, ElInput, ElInputNumber, ElTable, ElTableColumn } from 'element-plus'
import {onMounted,reactive,ref,computed,watch} from 'vue'
import {useRouter} from 'vue-router'
import {ElMessage} from 'element-plus'
import {knowledgeTree,previewRandomPaper,generateRandomPaper} from '../../api'
import {QUESTION_TYPES,typeLabel,typeCountSummary} from '../../utils/questionTypes'
import {scoreSummary,hundredPointExample} from '../../utils/randomPaperScores'
const router=useRouter(),name=ref(''),targetScore=ref(100),passScore=ref(70),busy=ref(false),chapters=ref([]),plan=ref(null)
const types=reactive(QUESTION_TYPES.map((t,i)=>({questionType:t.v,count:i===0?10:0,score:i===0?10:5})))
const summary=computed(()=>scoreSummary(types,targetScore.value,passScore.value)),total=computed(()=>summary.value.count),totalScore=computed(()=>summary.value.total)
watch([name,targetScore,passScore,types,chapters],()=>{plan.value=null},{deep:true})
function applyExample(){types.splice(0,types.length,...hundredPointExample());targetScore.value=100;passScore.value=70;ElMessage.success('已填入100分示例，请选择章节并检查题量')}
const leaves=(nodes,path='')=>nodes.flatMap(n=>n.children?.length?leaves(n.children,path+n.name+' / '):[{knowledgePointId:n.id,name:path+n.name,weight:1,questionCount:n.questionCount,questionTypeCounts:n.questionTypeCounts || {}}])
function payload(){return{paperName:name.value,passScore:passScore.value,totalScore:targetScore.value,types:types.filter(t=>t.count>0).map(t=>({...t})),chapters:chapters.value.filter(c=>c.selected&&c.weight>0).map(c=>({chapterId:c.chapterId,weight:c.weight,knowledgePoints:c.knowledgePoints.map(k=>({knowledgePointId:k.knowledgePointId,weight:k.weight}))}))}}
function validate(){
  if(!name.value || name.value.length>200){ElMessage.warning('请填写200字以内的试卷名称');return false}
  if(summary.value.errors.length){ElMessage.warning(summary.value.errors[0]);return false}
  if(!chapters.value.some(c=>c.selected&&c.weight>0)){ElMessage.warning('请勾选至少一个权重大于0的章节，仅修改权重不会自动选中');return false}
  return true
}
async function previewPlan(){if(busy.value||!validate())return;busy.value=true;const request=payload();try{const result=(await previewRandomPaper(request)).data;if(JSON.stringify(request)!==JSON.stringify(payload()))return ElMessage.warning('配置已修改，请重新检查题量与分布');plan.value=result}finally{busy.value=false}}
async function generate(){if(busy.value||!validate())return;busy.value=true;const request=payload();try{const result=(await previewRandomPaper(request)).data;if(JSON.stringify(request)!==JSON.stringify(payload()))return ElMessage.warning('配置已修改，请重新检查题量与分布');plan.value=result;if(!result.feasible)return ElMessage.warning('所选范围同题型总量不足，请补题、扩大选择范围或减少该题型数量');const r=await generateRandomPaper(request);ElMessage.success('随机试卷已生成并保存');router.push('/admin/papers/edit/'+r.data)}finally{busy.value=false}}
onMounted(async()=>{const roots=(await knowledgeTree()).data;chapters.value=roots.filter(n=>n.children?.length).map(n=>({chapterId:n.id,name:n.name,weight:1,selected:false,questionCount:n.questionCount,knowledgePoints:leaves(n.children)}))})
</script>
<style scoped>.rule-grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(440px,1fr));gap:14px}.rule-grid>div{display:flex;gap:10px;align-items:center}.rule-grid strong{min-width:90px}.chapter-rule{border:1px solid var(--line);padding:14px;margin:12px 0;border-radius:8px}.chapter-title,.knowledge-rules>div,.actions{display:flex;gap:14px;align-items:center;flex-wrap:wrap}.knowledge-rules{display:grid;grid-template-columns:repeat(auto-fit,minmax(320px,1fr));gap:12px;padding:16px 0 0}.knowledge-rules>div{justify-content:space-between;padding:8px 12px 8px 0;align-items:flex-start;flex-wrap:nowrap}.knowledge-info{flex:1;min-width:0;overflow-wrap:anywhere}.type-summary{display:block;margin-top:4px;line-height:1.65}.knowledge-rules .el-input-number{flex:0 0 120px;width:120px}p,small{color:var(--muted);line-height:1.7}.actions{margin:20px 0}</style>
