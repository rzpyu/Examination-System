<template>
  <div>
    <div class="page-head">
      <div><h2>{{ examName || '考试' }} · 实时监控</h2><p>前台每 3 秒刷新，后台暂停；失败逐步退避，切屏计数仍由服务器实时处理</p></div>
      <div><el-button :loading="loading" @click="load">刷新</el-button><el-button @click="$router.push('/admin/exams')">返回考试</el-button></div>
    </div>
    <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon style="margin-bottom:16px" />
    <div class="summary">
      <div class="card"><span>班级考生</span><strong>{{ students.length }}</strong></div>
      <div class="card"><span>正在作答</span><strong>{{ students.filter(s => s.recordStatus === 'ANSWERING').length }}</strong></div>
      <div class="card"><span>已交卷</span><strong>{{ students.filter(s => s.recordId && s.recordStatus !== 'ANSWERING').length }}</strong></div>
      <div class="card"><span>累计切屏</span><strong>{{ students.reduce((sum, s) => sum + (s.switchCount || 0), 0) }}</strong></div>
    </div>
    <div class="card">
      <div class="toolbar"><el-input v-model="keyword" placeholder="学号或姓名" clearable style="max-width:240px" /><el-checkbox v-model="anomalyFirst">异常置顶</el-checkbox><el-checkbox v-model="onlyAnomaly">只看异常</el-checkbox><el-button @click="download">导出当前筛选</el-button><span class="muted">最后更新 {{ updatedAt || '—' }}</span></div>
      <el-table :data="filtered" row-key="studentId" :row-class-name="({row})=>changedUntil[row.studentId]>Date.now()?'changed-row':''" empty-text="没有符合条件的考生">
        <el-table-column prop="studentNo" label="学号" min-width="120" />
        <el-table-column prop="name" label="姓名" min-width="100" />
        <el-table-column prop="className" label="班级" min-width="130" />
        <el-table-column prop="phone" label="手机号" min-width="140" />
        <el-table-column label="状态" width="110"><template #default="{ row }"><el-tag :type="row.recordStatus === 'ANSWERING' ? 'primary' : 'info'">{{ statusText[row.recordStatus] || row.recordStatus || '未开始' }}</el-tag></template></el-table-column>
        <el-table-column prop="switchCount" label="切屏次数" width="100" />
        <el-table-column label="最后活跃" min-width="175"><template #default="{ row }"><span :class="{ stale: isStale(row) }">{{ row.lastHeartbeatAt || '—' }}{{ isStale(row) ? '（心跳延迟）' : '' }}</span></template></el-table-column>
        <el-table-column prop="deadline" label="截止时间" min-width="175" />
        <el-table-column label="提交原因" min-width="115"><template #default="{ row }">{{ submitReason[row.submitType] || row.submitType || '—' }}</template></el-table-column>
        <el-table-column label="总分" width="80"><template #default="{ row }">{{ row.totalScore ?? '—' }}</template></el-table-column>
        <el-table-column label="操作" min-width="170"><template #default="{ row }">
          <el-button :disabled="!row.recordId" link type="primary" @click="showEvents(row)">行为日志</el-button>
          <el-button v-if="row.recordStatus === 'ANSWERING'" link type="danger" @click="force(row)">强制交卷</el-button>
        </template></el-table-column>
      </el-table>
    </div>
    <p class="muted">心跳延迟可能源于断网或浏览器后台限速。切屏记录反映浏览器行为，无法证明或排除使用其他设备等行为。</p>
    <el-drawer v-model="drawer" :title="`${selected?.name || ''} · 行为日志`" size="min(95vw, 760px)">
      <el-alert v-if="eventsError" :title="eventsError" type="error" :closable="false" style="margin-bottom:12px" />
      <el-table :data="events" empty-text="暂无行为事件">
        <el-table-column prop="createdAt" label="服务器时间" min-width="175" />
        <el-table-column label="类型" min-width="100"><template #default="{ row }">{{ row.eventType === 'SCREEN_LEAVE' ? '离开中' : row.eventType === 'SCREEN_SWITCH' ? '离开后已返回' : row.eventType }}</template></el-table-column>
        <el-table-column prop="hiddenSeconds" label="离开秒数" width="90" />
        <el-table-column label="计数" width="80"><template #default="{ row }">{{ row.counted === 1 || row.counted === true ? '已计入' : '未计入' }}</template></el-table-column>
        <el-table-column prop="eventId" label="事件编号" min-width="220" show-overflow-tooltip />
      </el-table>
    </el-drawer>
  </div>
</template>

<script setup>
import { ElAlert, ElButton, ElCheckbox, ElDrawer, ElInput, ElTable, ElTableColumn, ElTag } from 'element-plus'
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { examMonitor, examEvents, forceSubmitExam, getExam } from '../../api'
import { downloadBlob } from '../../utils/download'
const route = useRoute()
const students = ref([])
const examName = ref('')
const keyword = ref('')
const loading = ref(false)
const error = ref('')
const updatedAt = ref('')
const drawer = ref(false)
const selected = ref(null)
const events = ref([])
const eventsError = ref('')
let timer
let disposed = false
let failures=0
const anomalyFirst=ref(true),onlyAnomaly=ref(false),changedUntil=ref({})
const statusText = { NOT_STARTED: '未开始', ANSWERING: '答题中', MARKING: '待阅卷', SUBMITTED: '已交卷', FINISHED: '已完成' }
const submitReason = { MANUAL: '主动交卷', AUTO: '考试超时', TIMEOUT: '考试超时', CHEAT_LIMIT: '切屏超限', SCREEN_SWITCH: '切屏超限', SWITCH_LIMIT: '切屏超限', FORCE: '教师收卷', FORCED: '教师收卷', ADMIN: '教师收卷', UNPUBLISHED: '下架收卷', EXAM_STOPPED: '考试结束', STOPPED: '考试结束' }
function anomaly(row){return (isStale(row)?2:0)+(row.switchCount>0?1:0)}
const filtered = computed(() => students.value.filter(s => `${s.studentNo} ${s.name}`.includes(keyword.value.trim())&&(!onlyAnomaly.value||anomaly(s)>0)).sort((a,b)=>anomalyFirst.value?anomaly(b)-anomaly(a):0))
function isStale(row) { return row.recordStatus === 'ANSWERING' && row.lastHeartbeatAt && Date.now() - Date.parse(row.lastHeartbeatAt.replace(' ', 'T')) > 60000 }
async function loadEvents() {
  try { events.value = (await examEvents(route.params.id, selected.value.recordId)).data || []; eventsError.value = '' }
  catch { eventsError.value = '日志刷新失败，稍后自动重试。' }
}
async function load() {
  if (loading.value || disposed) return
  loading.value = true
  try {
    const next=(await examMonitor(route.params.id)).data || []
    const previous=new Map(students.value.map(s=>[s.studentId,`${s.recordStatus}:${s.switchCount}:${s.totalScore}`]))
    for(const s of next)if(previous.has(s.studentId)&&previous.get(s.studentId)!==`${s.recordStatus}:${s.switchCount}:${s.totalScore}`)changedUntil.value[s.studentId]=Date.now()+6000
    students.value=next
    failures=0
    updatedAt.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
    error.value = ''
    if (drawer.value && selected.value) await loadEvents()
  } catch { failures++;error.value = '监控刷新失败，保留上一次数据，正在重试。' }
  finally { loading.value = false;clearTimeout(timer);if(!disposed)timer=setTimeout(()=>{if(document.hidden){scheduleBackground();return}load()},Math.min(30000,3000*2**failures)) }
}
function scheduleBackground(){clearTimeout(timer);if(!disposed)timer=setTimeout(()=>document.hidden?scheduleBackground():load(),15000)}
function onVisibility(){if(!document.hidden){clearTimeout(timer);load()}}
function download(){const cell=v=>'"'+String(v??'').replace(/^[=+@\-\t\r]/,"'$&").replaceAll('"','""')+'"';const rows=[['学号','姓名','班级','状态','切屏次数','最后活跃'],...filtered.value.map(s=>[s.studentNo,s.name,s.className,statusText[s.recordStatus],s.switchCount,s.lastHeartbeatAt])];downloadBlob(new Blob(['\uFEFF'+rows.map(r=>r.map(cell).join(',')).join('\r\n')],{type:'text/csv;charset=utf-8'}),'考试监控.csv')}
async function showEvents(row) { selected.value = row; events.value = []; drawer.value = true; await loadEvents() }
async function force(row) {
  try {
    await ElMessageBox.confirm(`确认收取 ${row.name}（${row.studentNo}）的答卷？提交后不能继续修改。`, '强制交卷', { type: 'warning' })
    await forceSubmitExam(route.params.id, row.recordId)
    ElMessage.success('已强制交卷')
    await load()
  } catch { /* 取消或服务器拒绝时保留数据 */ }
}
onMounted(async () => {
  getExam(route.params.id).then(res => { examName.value = res.data.exam.examName }).catch(() => {})
  await load()
  document.addEventListener('visibilitychange',onVisibility)
})
onBeforeUnmount(() => { disposed = true; clearTimeout(timer);document.removeEventListener('visibilitychange',onVisibility) })
</script>

<style scoped>
.summary { display:grid; grid-template-columns:repeat(4,1fr); gap:16px; margin-bottom:16px; }
.summary .card { display:flex; flex-direction:column; gap:12px; }
.summary strong { font-size:30px; color:#1d4ed8; }
.summary span,.muted { color:#64748b; font-size:13px; line-height:1.7; }
.toolbar { display:flex; align-items:center; flex-wrap:wrap; gap:16px; margin-bottom:16px; }
:deep(.changed-row td){background:#ecfdf5!important}
.stale { color:#b45309; }
@media(max-width:700px) { .summary { grid-template-columns:repeat(2,1fr); } .page-head { flex-wrap:wrap; } }
</style>
