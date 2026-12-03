<template>
  <div>
    <div class="page-head">
      <div><h2>{{ form.id ? '编辑题目' : '新增题目' }}</h2><p>填空 / 简答 / 关键词解释由教师人工阅卷，参考答案仅阅卷可见</p></div>
      <el-button @click="backToList">返回</el-button>
    </div>
    <div class="card" v-loading="catalogLoading">
      <el-alert v-if="catalogError" type="error" :closable="false" title="章节或知识点加载失败，请重试；已填写的题目内容会保留。"><el-button link type="primary" @click="refreshCatalog">重新加载</el-button></el-alert>
      <el-alert v-if="staleDraft" type="warning" :closable="false" title="服务器题目或目录已变化，旧草稿未覆盖当前内容。恢复后请核对再提交。"><el-button link type="primary" @click="recoverStaleDraft">恢复旧草稿</el-button></el-alert>
      <el-form v-if="ready" label-width="100px" :inert="saving || switchVisible">
        <el-form-item label="题型">
          <el-radio-group :model-value="form.questionType" @update:model-value="switchType" :disabled="!ready || saving || switchVisible || knowledgeVisible || mediaBlocked">
            <el-radio-button v-for="t in QUESTION_TYPES" :key="t.v" :label="t.v">{{ t.l }}</el-radio-button>
          </el-radio-group>
          <div class="hint draft-hint" role="status">{{ dirty ? '当前题型有未保存修改' : '当前题型无未保存修改' }}。各题型草稿独立保存在当前浏览器标签页；点击“保存”才提交题库或试卷。</div>
        </el-form-item>
        <el-form-item label="所属章节">
          <div class="catalog-row">
            <el-select class="catalog-select" v-model="form.categoryId" @change="onChapterChange" :disabled="catalogError" filterable :placeholder="cats.length?'请选择大章节':'暂无章节，请先新增章节'">
              <el-option v-for="c in cats" :key="c.id" :label="c.categoryName" :value="c.id" />
            </el-select>
            <el-button :disabled="catalogError" @click="openKnowledge(0)">新增章节</el-button>
            <div class="hint">章节下再选具体知识点，例如“权限管理 → ACL 权限”。</div>
          </div>
        </el-form-item>
        <el-form-item label="题干"><el-input v-model="form.content" type="textarea" :rows="4" /><QuestionImageEditor v-model="form.contentImageIds" :context="mediaContext" label="题干图片" @state="imageState" /></el-form-item>
        <el-form-item v-if="isChoice" label="选项">
          <div class="option-list"><div v-for="(o, i) in form.options" :key="i" class="opt">
            <el-input v-model="o.optionKey" aria-label="选项编号" />
            <el-input v-model="o.optionContent" />
            <el-checkbox :model-value="o.isCorrect === 1" @change="(v) => toggleCorrect(i, v)">正确答案</el-checkbox>
            <el-button link @click="form.options.splice(i,1)" :disabled="mediaBlocked">删</el-button>
            <QuestionImageEditor class="option-images" v-model="o.imageIds" :context="mediaContext" :label="`选项${i+1}图片`" @state="imageState" />
          </div>
          <el-button :disabled="mediaBlocked" @click="addOpt">加选项</el-button></div>
        </el-form-item>
        <el-form-item v-if="form.questionType === 'FILL' || form.questionType === 'COMMAND' || isSubjective(form.questionType)" :label="isSubjective(form.questionType) ? '参考答案' : '标准答案'">
          <el-input v-model="form.correctAnswer" type="textarea" :rows="3" :placeholder="form.questionType === 'FILL' ? '多个空用 | 分隔；由教师结合题意判断答案顺序及部分得分' : form.questionType === 'COMMAND' ? '填写标准命令；区分大小写，不执行命令' : '阅卷参考，不会发给学生'" />
        </el-form-item>
        <template v-if="form.questionType==='COMMAND'">
          <el-form-item label="判定规则"><el-select v-model="form.commandRule.mode"><el-option label="忽略首尾空白（区分大小写）" value="TRIM"/><el-option label="精确匹配（包括空白）" value="EXACT"/></el-select><div class="hint">仅对命令文本自动判分，不执行命令；不忽略参数顺序、引号、内部空格或大小写。</div></el-form-item>
          <el-form-item label="等价命令"><div style="width:100%"><div v-for="(_,i) in form.commandRule.alternatives" :key="i" class="command-alternative"><el-input v-model="form.commandRule.alternatives[i]" maxlength="2000" :aria-label="`等价命令${i+1}`"/><el-button link type="danger" @click="form.commandRule.alternatives.splice(i,1)">删除</el-button></div><el-button :disabled="form.commandRule.alternatives.length>=10" @click="form.commandRule.alternatives.push('')">添加等价命令</el-button><div class="hint">最多10条。命中标准答案或任一等价命令即可得满分，否则0分。</div></div></el-form-item>
        </template>
        <el-form-item label="解析"><el-input v-model="form.analysis" type="textarea" :rows="2" /><QuestionImageEditor v-model="form.analysisImageIds" :context="mediaContext" label="解析图片" @state="imageState" /></el-form-item>
        <el-form-item label="默认分"><el-input-number v-model="form.defaultScore" :min="0" :step="1" /></el-form-item>
        <el-form-item label="难度">
          <el-rate v-model="form.difficulty" :max="3" />
        </el-form-item>
        <el-form-item label="可见范围">
          <el-radio-group v-model="form.visibility">
            <el-radio label="PUBLIC">公共题库</el-radio>
            <el-radio label="PRIVATE">仅自己</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="!isFixedPaper" label="所属知识点" required>
          <div class="catalog-row">
            <el-select class="catalog-select" v-model="form.primaryKnowledgePointId" :disabled="!chapter || catalogError" filterable :placeholder="chapter?'请选择章节内的具体知识点':'请先选择所属章节'">
              <el-option v-for="k in knowledgeOptions" :key="k.id" :label="k.name" :value="k.id" />
            </el-select>
            <el-button type="primary" plain :disabled="!chapter || catalogError" @click="openKnowledge(form.categoryId)">新增知识点</el-button>
            <div class="hint" v-if="chapter && !chapterLeaves.length">当前章节暂无细分知识点，已提供“综合（待细分）”；保存题目时才创建，也可直接新增具体知识点。</div>
            <div class="hint" v-else-if="!chapter">请先选择或新增章节，再选择知识点。</div>
          </div>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="saving" :disabled="!ready || catalogError || catalogLoading || switchVisible" @click="save">保存</el-button>
          <el-button :disabled="!ready || saving || switchVisible" @click="saveDraft">保存当前题型草稿</el-button>
        </el-form-item>
      </el-form>
    </div>
    <el-dialog append-to-body :model-value="switchVisible" @update:model-value="v => !v && resolveSwitch(false)" title="未保存的修改" width="min(540px,94vw)" :close-on-click-modal="false">
      <p>当前{{ typeLabel(form.questionType) }}有未保存的编辑内容，{{ pendingAction }}前请选择处理方式。</p>
      <p class="hint">保存草稿允许题目尚未填写完整，仅保存到当前浏览器标签页，不会提交题库。放弃修改会恢复该题型上次保存的内容；取消则继续当前编辑。</p>
      <template #footer>
        <el-button @click="resolveSwitch(false)">取消</el-button>
        <el-button type="warning" plain @click="discardAndContinue">放弃修改并继续</el-button>
        <el-button type="primary" @click="saveAndContinue">保存草稿并继续</el-button>
      </template>
    </el-dialog>
    <el-dialog append-to-body v-model="knowledgeVisible" :title="knowledgeParentId?'新增知识点':'新增章节'" width="min(520px,94vw)" :close-on-click-modal="false" :close-on-press-escape="!creatingKnowledge" :show-close="!creatingKnowledge">
      <p v-if="knowledgeParentId">所属章节：{{ chapter?.name }}。创建后自动选中，已填写的题目内容会保留。</p>
      <el-form label-position="top" @submit.prevent="createKnowledge">
        <el-form-item :label="knowledgeParentId?'知识点名称':'章节名称'" required><el-input v-model="knowledgeName" maxlength="100" show-word-limit :disabled="creatingKnowledge" :placeholder="knowledgeParentId?'例如：Pod 副本与 Deployment':'例如：Kubernetes'" /></el-form-item>
      </el-form>
      <template #footer><el-button :disabled="creatingKnowledge" @click="knowledgeVisible=false">取消</el-button><el-button type="primary" :loading="creatingKnowledge" @click="createKnowledge">创建并选中</el-button></template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ElAlert, ElButton, ElCheckbox, ElDialog, ElForm, ElFormItem, ElInput, ElInputNumber, ElOption, ElRadio, ElRadioButton, ElRadioGroup, ElRate, ElSelect } from 'element-plus'
import { computed, onMounted, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getQuestion, saveQuestion, saveCopiedQuestion, listCategories, knowledgeTree, saveKnowledge } from '../../api'
import { QUESTION_TYPES, typeLabel, isSubjective, isChoice as isChoiceType } from '../../utils/questionTypes'
import { createQuestionDrafts, questionTemplate } from '../../utils/questionDrafts'
import { useUserStore } from '../../stores/user'
import QuestionImageEditor from '../../components/QuestionImageEditor.vue'

const route = useRoute()
const router = useRouter()
const user = useUserStore()
const ready = ref(false)
const switchVisible = ref(false)
const pendingAction = ref('切换题型')
const revision = ref(0)
const staleDraft = ref('')
const allowLeave = ref(false)
let drafts, draftKey, switchResolver
const cats = ref([])
const tree = ref([])
const catalogLoading = ref(false)
const catalogError = ref(false)
const saving = ref(false)
const imageStates=reactive(new Map())
const mediaBlocked=computed(()=>[...imageStates.values()].some(s=>s.busy||s.error))
const mediaContext=computed(()=>({questionId:form.id}))
function imageState(value){if(value.busy||value.error)imageStates.set(value.key,value);else imageStates.delete(value.key)}
function checkMedia(){if(mediaBlocked.value){ElMessage.warning('图片正在导入或导入失败，请等待完成、重新选择或取消本次导入');return false}return true}
const knowledgeVisible = ref(false)
const creatingKnowledge = ref(false)
const knowledgeParentId = ref(0)
const knowledgeName = ref('')
const form = reactive({
  id: null, primaryKnowledgePointId:null, categoryId: null, questionType: 'SINGLE', content: '', correctAnswer: '', analysis: '',
  difficulty: 1, defaultScore: 5, visibility: 'PUBLIC', options: [], knowledgePointIds: []
})
const flatten=(nodes,path='')=>nodes.flatMap(n=>n.children?.length?flatten(n.children,path+n.name+' / '):[{id:n.id,name:path+n.name}])
const chapter=computed(()=>tree.value.find(n=>String(n.id)===String(form.categoryId)))
const chapterLeaves=computed(()=>flatten(chapter.value?.children||[]))
const knowledgeOptions=computed(()=>chapterLeaves.value.length?chapterLeaves.value:chapter.value?[{id:chapter.value.id,name:'综合（待细分）'}]:[])
const isFixedPaper=computed(()=>route.query.paperId && form.sourceType==='PAPER')
const isChoice = computed(() => isChoiceType(form.questionType))
const dirty = computed(() => { revision.value; return !allowLeave.value && !!drafts && drafts.dirty(form) })

function applyDraft(snapshot) {
  Object.assign(form, snapshot)
  form.knowledgePointIds = form.primaryKnowledgePointId ? [form.primaryKnowledgePointId] : []
  revision.value++
}
function saveDraft() {
  if (!ready.value || saving.value || !checkMedia()) return false
  try {
    drafts.save(form, raw => sessionStorage.setItem(draftKey, raw))
    revision.value++
    ElMessage.success('当前题型草稿已保存到本标签页，尚未提交题库')
    return true
  } catch {
    ElMessage.error('草稿保存失败，请检查浏览器存储空间；内容已保留，未继续切换')
    return false
  }
}
function resolveSwitch(allowed) {
  switchVisible.value = false
  const resolve = switchResolver; switchResolver = null
  resolve?.(allowed)
}
function discardAndContinue() { applyDraft(drafts.discard()); resolveSwitch(true) }
function saveAndContinue() { if (saveDraft()) resolveSwitch(true) }
async function ensureClean(action) {
  if (saving.value || switchResolver || !ready.value || !checkMedia()) return false
  if (!dirty.value) return true
  pendingAction.value = action
  switchVisible.value = true
  return new Promise(resolve => { switchResolver = resolve })
}
async function switchType(type) {
  if (type === form.questionType || !QUESTION_TYPES.some(t => t.v === type)) return
  if (!await ensureClean('切换题型')) return
  const target = drafts.activate(type, form)
  if (target) applyDraft(target)
}
async function recoverStaleDraft() {
  if (!await ensureClean('恢复旧草稿')) return
  try {
    if (!drafts.restore(staleDraft.value, true)) throw new Error('invalid draft')
    applyDraft(drafts.get(drafts.active));staleDraft.value=''
  } catch {ElMessage.error('旧草稿格式无效，当前内容已保留')}
}

function onChapterChange() {
  form.primaryKnowledgePointId=chapter.value && !chapterLeaves.value.length?chapter.value.id:null
}
async function refreshCatalog() {
  if(catalogLoading.value)return false
  catalogLoading.value=true
  try {
    const [categories,knowledge]=await Promise.all([listCategories(),knowledgeTree()])
    cats.value=categories.data;tree.value=knowledge.data;catalogError.value=false
    if(!form.categoryId && !route.params.id && cats.value[0]) {form.categoryId=cats.value[0].id;onChapterChange()}
    return true
  } catch {catalogError.value=true;return false}
  finally {catalogLoading.value=false}
}
function openKnowledge(parentId) {
  knowledgeParentId.value=parentId;knowledgeName.value='';knowledgeVisible.value=true
}
async function createKnowledge() {
  if(creatingKnowledge.value)return
  const name=knowledgeName.value.trim()
  if(!name)return ElMessage.warning(knowledgeParentId.value?'请填写知识点名称':'请填写章节名称')
  creatingKnowledge.value=true
  try {
    const {data}=await saveKnowledge({parentId:knowledgeParentId.value,name,sortNo:0,status:1})
    knowledgeVisible.value=false
    form.categoryId=knowledgeParentId.value || data.id
    form.primaryKnowledgePointId=data.id
    const loaded=await refreshCatalog()
    ElMessage.success(loaded?'已创建并选中，题目内容已保留':'已创建，目录加载失败，请点击重新加载')
  } catch {/* The request interceptor displays the error; keep the draft and dialog. */}
  finally {creatingKnowledge.value=false}
}

function addOpt() {
  const keys = 'ABCDEFGH'
  form.options.push({ optionKey: keys[form.options.length] || 'X', optionContent: '', isCorrect: 0 })
}
function toggleCorrect(i, v) {
  if (form.questionType === 'SINGLE' || form.questionType === 'JUDGE') {
    form.options.forEach((o, idx) => { o.isCorrect = idx === i && v ? 1 : 0 })
  } else {
    form.options[i].isCorrect = v ? 1 : 0
  }
}
async function save() {
  if(!ready.value || saving.value || switchVisible.value || catalogLoading.value || catalogError.value || !checkMedia())return
  if(!isFixedPaper.value && (!chapter.value || !knowledgeOptions.value.some(k=>String(k.id)===String(form.primaryKnowledgePointId)))) return ElMessage.warning('请选择所属章节和具体知识点')
  form.knowledgePointIds = form.primaryKnowledgePointId?[form.primaryKnowledgePointId]:[]
  saving.value=true
  try {
    const editingExisting=!!form.id
    const response=route.query.paperId?await saveCopiedQuestion(route.query.paperId,form.id,{...form}):await saveQuestion({...form})
    if(!form.id)form.id=response.data
    try { drafts.submitted(editingExisting?form:null,raw=>sessionStorage.setItem(draftKey,raw)) }
    catch {ElMessage.warning('题目已提交，但浏览器草稿未能更新；下次打开请核对草稿')}
    ElMessage.success('已保存')
    allowLeave.value=true
    backToList()
  } catch {/* Keep all entered content when validation or saving fails. */}
  finally {saving.value=false}
}
function backToList() {
  if(route.query.paperId)router.push(`/admin/papers/edit/${route.query.paperId}`)
  else router.push({ path: '/admin/questions', query: route.query })
}
async function initialize() {
  ready.value=false; allowLeave.value=false;staleDraft.value='';drafts=null; revision.value++
  for (const key of Object.keys(form)) delete form[key]
  Object.assign(form, {id:null, ...questionTemplate('SINGLE'), knowledgePointIds:[]})
  await refreshCatalog()
  try {
  if (route.params.id) {
    const res = await getQuestion(route.params.id)
    Object.assign(form, res.data)
    form.commandRule ||= {mode:"TRIM",alternatives:[]}
    form.contentImageIds ||= [];form.analysisImageIds ||= []
    form.primaryKnowledgePointId=res.data.primaryKnowledgePointId || res.data.knowledgePointIds?.[0]
  } else {
    const knowledgeId=route.query.knowledgePointId || route.query.knowledgeScopeId
    const selected=tree.value.find(n=>String(n.id)===String(route.query.categoryId) || (knowledgeId && (String(n.id)===String(knowledgeId) || flatten(n.children||[]).some(k=>String(k.id)===String(knowledgeId)))))
    form.categoryId=(selected || cats.value[0])?.id ?? null
    onChapterChange()
    const leaf=chapterLeaves.value.find(k=>String(k.id)===String(knowledgeId))
    if(leaf)form.primaryKnowledgePointId=leaf.id
  }
  drafts=createQuestionDrafts(form)
  const scope={userId:user.user?.userId,username:user.user?.username,questionId:route.params.id || 'new',paperId:route.query.paperId || null,categoryId:route.query.categoryId || null,knowledgeId:route.query.knowledgePointId || route.query.knowledgeScopeId || null}
  draftKey='xxhf-question-drafts-v1:'+JSON.stringify(scope)
  try {
    const raw=sessionStorage.getItem(draftKey)
    if(raw) {
      if(drafts.restore(raw)) {applyDraft(drafts.get(drafts.active));ElMessage.info('已恢复本标签页保存的题型草稿')}
      else staleDraft.value=raw
    }
  } catch {ElMessage.warning('无法读取浏览器草稿，已加载题目原文')}
  ready.value=true;revision.value++
  } catch { ElMessage.error('题目加载失败，请刷新重试；暂不可切换或保存') }
}
onMounted(initialize)
onBeforeRouteLeave(() => allowLeave.value || (!ready.value && !saving.value) || ensureClean('离开编辑页'))
onBeforeRouteUpdate(() => ensureClean('打开其他题目'))
watch(() => route.fullPath, () => { if(route.path.startsWith('/admin/questions/edit'))initialize() })
function beforeUnload(event) { if(dirty.value) {event.preventDefault();event.returnValue=''} }
window.addEventListener('beforeunload',beforeUnload)
onBeforeUnmount(() => {window.removeEventListener('beforeunload',beforeUnload);resolveSwitch(false)})
</script>

<style scoped>
.option-list { width:100%; }
.option-images { grid-column:1 / -1; }
.command-alternative { display:flex;gap:8px;margin-bottom:8px; }
.opt { display: grid; grid-template-columns: 56px minmax(120px,1fr) auto auto; gap: 8px; align-items: center; margin-bottom: 8px; width:100%; max-width:800px; }
.opt .el-button { margin-left:0; }
.catalog-row { display:flex; flex-wrap:wrap; gap:8px; align-items:center; width:100%; }
.catalog-select { width:min(100%,360px); }
.catalog-row .hint { flex-basis:100%; margin-top:0; }
.hint { margin-top: 6px; color: var(--muted); font-size: 12px; line-height: 1.5; }
.draft-hint { flex-basis:100%; }
@media(max-width:700px) { .opt { grid-template-columns:48px minmax(80px,1fr); } .opt .el-checkbox { grid-column:2; } }
</style>
