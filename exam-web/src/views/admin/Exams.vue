<template>
  <div>
    <div class="page-head">
      <div><h2>考试</h2><p>试卷是内容，考试是一次真实发布</p></div>
      <el-button type="primary" @click="$router.push('/admin/exams/edit')">新建考试</el-button>
    </div>
    <div class="card">
      <el-form inline><el-input v-model="query.keyword" placeholder="考试名称" clearable style="width:220px" /><el-select v-model="query.status" clearable placeholder="未归档考试" style="width:180px" @change="query.page=1;load()"><el-option v-for="(name,value) in {DRAFT:'草稿',PUBLISHED:'已发布',FINISHED:'已结束',ARCHIVED:'已归档',DELETED:'回收站'}" :key="value" :label="name" :value="value" /></el-select><el-button type="primary" @click="query.page=1;load()">查询</el-button></el-form>
      <el-table :data="table.records">
        <el-table-column label="名称"><template #default="{ row }">{{ row.exam.examName }}</template></el-table-column>
        <el-table-column prop="paperName" label="试卷" />
        <el-table-column label="时间" width="220">
          <template #default="{ row }">{{ row.exam.startTime }} ~ {{ row.exam.endTime }}<small v-if="row.exam.stoppedAt" style="display:block">实际停止：{{ row.exam.stoppedAt }}</small></template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }"><el-tag size="small">{{ map[row.runtimeStatus] || row.runtimeStatus }}</el-tag></template>
        </el-table-column>
        <el-table-column label="指定班级" min-width="150"><template #default="{ row }">{{ row.classNames?.join('、') || '旧版个人名单' }}</template></el-table-column>
        <el-table-column prop="studentCount" label="考生" width="80" />
        <el-table-column prop="submittedCount" label="已交" width="80" />
        <el-table-column label="操作" min-width="440">
          <template #default="{ row }">
            <ResourceLifecycleActions type="exams" :id="row.exam.id" :status="row.exam.status" :title="row.exam.examName" @changed="load"/>
            <el-button v-if="row.exam.status==='ARCHIVED'" link @click="releaseRoster(row)">释放名单</el-button>
            <el-button v-if="row.runtimeStatus==='ARCHIVED'" link type="success" @click="archive(row,true)">恢复归档</el-button>
            <el-button v-else-if="['DRAFT','FINISHED'].includes(row.runtimeStatus)" link type="warning" @click="archive(row,false)">归档</el-button>
            <el-button v-if="row.exam.status==='DRAFT'" link type="primary" @click="$router.push(`/admin/exams/edit/${row.exam.id}`)">编辑</el-button>
            <el-button v-if="row.exam.status==='DRAFT'" link type="success" @click="pub(row)">发布</el-button>
            <el-button v-if="row.exam.status==='PUBLISHED'" link type="warning" @click="stop(row)">停止</el-button>
            <el-button v-if="row.exam.status==='PUBLISHED'" link type="danger" @click="unpublish(row)">下架</el-button>
            <el-button link type="primary" @click="$router.push(`/admin/exams/${row.exam.id}/monitor`)">监控</el-button>
            <el-button link type="primary" @click="openVisibility(row)">成绩公布</el-button>
            <el-button link @click="$router.push(`/admin/analysis?examId=${row.exam.id}`)">分析</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination style="margin-top:12px" background layout="total, sizes, prev, pager, next, jumper" :page-sizes="[10,20,50,100]" v-model:page-size="query.size" @size-change="query.page=1;load()" :total="table.total" v-model:current-page="query.page" @current-change="load" />
    </div>
    <el-dialog v-model="visibilityDialog" title="公布设置" width="420px">
      <p>{{ visibility.examName }}</p>
      <el-form label-width="100px">
        <el-form-item label="公布成绩"><el-switch v-model="visibility.resultVisible" :active-value="1" :inactive-value="0" /></el-form-item>
        <el-form-item label="公布答案"><el-switch v-model="visibility.answerVisible" :active-value="1" :inactive-value="0" /></el-form-item>
      </el-form>
      <p style="font-size:13px;color:#64748b">学生仅在全部阅卷完成后，按此配置查看成绩与答案。</p>
      <template #footer><el-button @click="visibilityDialog=false">取消</el-button><el-button type="primary" :loading="savingVisibility" @click="saveVisibility">保存</el-button></template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ElButton, ElDialog, ElForm, ElFormItem, ElPagination, ElSwitch, ElTable, ElTableColumn, ElTag } from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import ResourceLifecycleActions from '../../components/ResourceLifecycleActions.vue'
import { releaseExamAudience } from '../../api'
import { pageExams, publishExam, stopExam, unpublishExam, setExamVisibility, archiveExam, restoreExam } from '../../api'
import { ElInput,ElSelect,ElOption } from 'element-plus'
const map = { DRAFT: '草稿', PUBLISHED: '未开始', ONGOING: '进行中', FINISHED: '已结束' }
map.ARCHIVED='已归档';map.DELETED='回收站'
const query = reactive({ page: 1, size: 10, keyword:'', status:'' })
async function archive(row,restore){try{await ElMessageBox.confirm(restore?'恢复到归档前的草稿或已结束状态？':'归档会保存名单身份快照并释放实时班级/学生关联，历史答卷和成绩保留。原班级或学生删除后不能直接恢复原分配。','考试归档',{type:'warning'});await (restore?restoreExam:archiveExam)(row.exam.id);await load()}catch{}}
const table = reactive({ records: [], total: 0 })
const visibilityDialog = ref(false)
const savingVisibility = ref(false)
const visibility = reactive({ id: null, examName: '', resultVisible: 0, answerVisible: 0 })
function openVisibility(row) {
  Object.assign(visibility, row.exam)
  visibilityDialog.value = true
}
async function saveVisibility() {
  if (savingVisibility.value) return
  savingVisibility.value = true
  try {
    await setExamVisibility(visibility.id, { resultVisible: visibility.resultVisible, answerVisible: visibility.answerVisible })
    ElMessage.success('公布设置已更新')
    visibilityDialog.value = false
    await load()
  } catch { /* 请求层展示错误 */ } finally { savingVisibility.value = false }
}
let loadVersion=0
async function load() {
  const version=++loadVersion
  try { const res = await pageExams({...query})
  if(version!==loadVersion)return
  table.records = res.data.records
  table.total = res.data.total } catch {/* displayed error */}
}
async function pub(row) {
  try {
    await ElMessageBox.confirm('发布后指定考生可见该考试，并在开始时间后进入作答。', '发布考试')
    await publishExam(row.exam.id)
    ElMessage.success('已发布')
    await load()
  } catch { /* 取消或失败时保留列表 */ }
}
async function stop(row) {
  try {
    await ElMessageBox.confirm('提前结束本场考试并收取正在作答的答卷？原计划结束时间保留，实际停止时间单独记录。', '停止考试', { type: 'warning' })
    await stopExam(row.exam.id)
    await load()
  } catch { /* 取消或失败 */ }
}
async function unpublish(row) {
  try {
    await ElMessageBox.confirm('未产生答卷的考试将回到草稿；已有答卷时将结束考试并强制收卷。', '下架考试', { type: 'warning' })
    await unpublishExam(row.exam.id)
    ElMessage.success('考试已下架')
    await load()
  } catch { /* 取消或失败 */ }
}
async function releaseRoster(row){try{await ElMessageBox.confirm('保存班级、学生身份快照后释放实时名单关联，历史监控与答卷保留。原班级/学生删除后将无法直接恢复原考试分配。','释放归档名单',{type:'warning'});await releaseExamAudience(row.exam.id);ElMessage.success('名单已释放，历史快照保留');await load()}catch{/* displayed error or cancel */}}
onMounted(load)
</script>
