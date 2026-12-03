<template>
  <div v-if="detail">
    <div class="page-head">
      <div>
        <h2>阅卷 · {{ detail.studentName }}（{{ detail.studentNo }}）</h2>
        <p>{{ detail.examName }} · 客观题 {{ detail.record.objectiveScore }} 分</p>
      </div>
      <el-button @click="$router.push('/admin/marking')">返回列表</el-button>
    </div>
    <CandidateIdentity :name="detail.studentName" :student-no="detail.studentNo" :phone="detail.phone" :class-name="detail.className" />
    <p role="status">人工阅卷进度：{{ markedCount }} / {{ subjectiveCount }}。Ctrl + Enter 保存并继续批改。</p>
    <div class="mark">
      <aside>
        <div v-for="(a, i) in detail.answers" :key="a.id" class="qno" :class="{ on: i===idx, essay: needsManualReview(a), done: a.markedAt }" @click="idx=i">
          {{ i + 1 }}
        </div>
      </aside>
      <section class="card" v-if="cur">
        <div class="meta">{{ typeLabel(cur.questionTypeSnapshot) }} · {{ cur.questionScore }} 分</div>
        <div class="stem">{{ cur.questionContentSnapshot }}</div>
        <QuestionImages :ids="parse(cur.contentImageIdsSnapshot,[])" :context="{recordId:route.params.recordId}" />
        <div v-for="o in parse(cur.optionsSnapshot,[])" :key="o.optionKey">{{o.optionKey}}. {{o.optionContent}}<QuestionImages :ids="o.imageIds || []" :context="{recordId:route.params.recordId}" /></div>
        <h4>学生作答</h4>
        <pre>{{ cur.studentAnswer || '（未作答）' }}</pre>
        <h4>参考答案</h4>
        <pre>{{ cur.correctAnswerSnapshot }}</pre>
        <template v-if="cur.questionTypeSnapshot==='COMMAND'"><p>判定规则：{{parse(cur.commandRuleSnapshot,{}).mode==='EXACT'?'精确匹配':'忽略首尾空白'}}（区分大小写）</p><pre v-for="(a,i) in parse(cur.commandRuleSnapshot,{}).alternatives || []" :key="i">等价命令：{{a}}</pre></template>
        <p v-if="cur.analysisSnapshot">解析：{{cur.analysisSnapshot}}</p>
        <QuestionImages :ids="parse(cur.analysisImageIdsSnapshot,[])" :context="{recordId:route.params.recordId}" />
        <template v-if="needsManualReview(cur)">
          <p v-if="cur.questionTypeSnapshot==='FILL'">填空题由教师结合题意判断答案顺序、同义表达与完整性，可给部分分。</p>
          <el-form-item label="给分">
            <el-input-number v-model="score" :min="0" :max="Number(cur.questionScore)" :precision="2" :step="0.5" />
          </el-form-item>
          <el-input v-model="comment" type="textarea" :rows="3" placeholder="评语（可选）" />
          <el-select v-model="comment" clearable placeholder="选择常用评语" style="width:100%;margin-top:10px"><el-option v-for="text in comments" :key="text" :label="text" :value="text" /></el-select>
          <div style="margin-top:12px"><el-button :disabled="saving" @click="score=Number(cur.questionScore)">满分</el-button><el-button :disabled="saving" @click="score=0">零分</el-button><el-button type="primary" :loading="saving" @click="save(false)">保存本题分数</el-button><el-button type="success" :disabled="saving" @click="save(true)">保存并继续批改</el-button></div>
        </template>
        <template v-else>
          <p>按原评分策略自动评分：{{ cur.score }} 分</p>
        </template>
      </section>
    </div>
  </div>
</template>

<script setup>
import { ElButton, ElFormItem, ElInput, ElInputNumber } from 'element-plus'
import QuestionImages from '../../components/QuestionImages.vue'
import CandidateIdentity from '../../components/CandidateIdentity.vue'
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { markingDetail, markAnswer, markingList } from '../../api'
import { ElSelect,ElOption } from 'element-plus'
import { typeLabel, needsManualReview } from '../../utils/questionTypes'

function parse(value,fallback){try{return value?JSON.parse(value):fallback}catch{return fallback}}
const route = useRoute()
const router=useRouter(),saving=ref(false),comments=['答案完整，表达清晰','核心知识点正确，细节有待完善','思路基本正确，需补充关键步骤','概念理解有偏差，请复习相关知识点','未作答']
const detail = ref(null)
const idx = ref(0)
const score = ref(0)
const comment = ref('')
const cur = computed(() => detail.value?.answers?.[idx.value])
const subjectiveCount=computed(()=>detail.value?.answers.filter(a=>needsManualReview(a)).length || 0)
const markedCount=computed(()=>detail.value?.answers.filter(a=>needsManualReview(a)&&a.markedAt).length || 0)

watch(cur, (a) => {
  if (!a) return
  score.value = Number(a.score || 0)
  comment.value = a.comment || ''
})

async function load() {
  detail.value = (await markingDetail(route.params.recordId)).data
  const first = detail.value.answers.findIndex(a => needsManualReview(a) && !a.markedAt)
  idx.value = first >= 0 ? first : 0
}
async function save(continuous=false) {
  if(saving.value || !cur.value || !needsManualReview(cur.value))return
  saving.value=true
  try {
    await markAnswer(cur.value.id, { score: score.value, comment: comment.value });ElMessage.success('已保存');await load()
    if(continuous && detail.value.record.recordStatus==='FINISHED'){
      const pending=(await markingList({status:'MARKING'})).data.filter(r=>r.record.id!==detail.value.record.id)
      const next=pending.find(r=>r.record.examId===detail.value.record.examId) || pending[0]
      if(next)await router.push(`/admin/marking/${next.record.id}`);else ElMessage.success('所有可访问的待阅答卷已批改完成')
    }
  }finally{saving.value=false}
}
function shortcut(e){if(e.ctrlKey&&e.key==='Enter'){e.preventDefault();save(true)}}
watch(()=>route.params.recordId,load,{immediate:true})
onMounted(()=>window.addEventListener('keydown',shortcut))
onBeforeUnmount(()=>window.removeEventListener('keydown',shortcut))
</script>

<style scoped>
.mark { display: grid; grid-template-columns: 88px 1fr; gap: 16px; }
aside { display: flex; flex-wrap: wrap; align-content: flex-start; gap: 8px; }
.qno {
  width: 36px; height: 36px; border: 1px solid var(--line); border-radius: 8px;
  display: grid; place-items: center; cursor: pointer; background: #fff;
}
.qno.essay { border-color: #f59e0b; }
.qno.done { background: #dcfce7; }
.qno.on { background: #1d4ed8; color: #fff; border-color: #1d4ed8; }
.stem { font-size: 16px; line-height: 1.7; margin: 8px 0 16px; }
pre { white-space: pre-wrap; background: #f8fafc; padding: 12px; border-radius: 8px; }
.meta { color: var(--muted); }
</style>
