<template>
  <div class="students-page">
    <div class="page-head">
      <div>
        <h2>学生管理</h2>
        <p>按班级配置学生账户，支持学号或姓名配合密码登录；姓名、班级和手机号必填</p>
      </div>
      <el-button v-if="activeTab === 'list'" type="primary" @click="open()">新增学生</el-button>
    </div>

    <div class="card students-card" v-loading="listLoading || batchBusy">
      <el-tabs v-model="activeTab" class="students-tabs">
        <el-tab-pane label="学生列表" name="list">
          <el-form class="list-filters" inline>
            <el-input v-model="query.keyword" placeholder="姓名 / 学号" clearable class="filter-input" @keyup.enter="search" />
            <el-select v-model="query.classId" placeholder="全部班级" clearable filterable class="filter-class" @change="search"><el-option v-for="c in classes" :key="c.id" :label="c.className" :value="c.id" /></el-select>
            <el-button type="primary" @click="search">查询</el-button>
          </el-form>
          <BatchDeleteBar :selected="selected" label="学生" :action="batchDeleteStudents" :disabled="batchBusy" @busy-change="deleteBusy=$event" @deleted="load">
            <el-button type="success" plain :disabled="!selected.length || selected.length>200 || batchBusy || deleteBusy" @click="changeStatus(1)">批量启用</el-button>
            <el-button type="warning" plain :disabled="!selected.length || selected.length>200 || batchBusy || deleteBusy" @click="changeStatus(0)">批量停用</el-button>
            <el-button :disabled="!selected.length || selected.length>200 || batchBusy || deleteBusy" @click="transferVisible=true">批量转班</el-button>
          </BatchDeleteBar>
      <el-table ref="selectionTable" row-key="id" @selection-change="selected=$event" :data="table.records" empty-text="暂无学生，点击“新增学生”或使用批量导入">
        <el-table-column type="selection" width="48" />
            <el-table-column prop="studentNo" label="学号" min-width="140" />
            <el-table-column prop="name" label="姓名" min-width="100" />
            <el-table-column prop="department" label="部门" min-width="120" />
            <el-table-column prop="className" label="班级" min-width="120" />
            <el-table-column prop="phone" label="手机" min-width="130" />
            <el-table-column label="状态" min-width="160"><template #default="{row}">{{ row.deleted?'已删除（数据保留）':row.retired?'已退役':row.status===1?'启用':'停用' }}</template></el-table-column>
            <el-table-column label="操作" min-width="240" fixed="right">
              <template #default="{ row }">
                <el-button v-if="!row.retired" link type="primary" @click="open(row)">编辑</el-button><AccountLifecycleActions type="students" :row="row" @changed="load"/>
                <el-button link type="danger" @click="remove(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-pagination class="student-pagination" background layout="total, sizes, prev, pager, next, jumper" :page-sizes="[10, 50, 100, 200]" :page-size="query.size" @size-change="changeSize" :total="table.total" :current-page="query.page" @current-change="changePage" />
        </el-tab-pane>

        <el-tab-pane label="批量导入" name="import">
          <div class="import-heading">
            <h3>按模板批量添加学生</h3>
            <p>下载模板、填写学生信息，再上传 Excel 文件。导入后可查看每行结果。</p>
          </div>

          <div class="import-steps">
            <section class="import-step">
              <div class="step-heading"><span class="step-number">1</span><h4>下载并填写模板</h4></div>
              <p>第一张工作表每行填写一位学生。学号、姓名、班级、手机号和初始密码必填，班级须提前建立。</p>
              <el-button type="primary" plain :loading="tplLoading" @click="downloadTemplate">下载默认模板</el-button>
            </section>
            <section class="import-step">
              <div class="step-heading"><span class="step-number">2</span><h4>上传填写好的文件</h4></div>
              <p>支持 .xlsx 和 .xls，单次最多 2000 行；已有学号会跳过。</p>
              <el-upload class="student-upload" drag :show-file-list="false" accept=".xlsx,.xls" :disabled="importing" :http-request="onImport">
                <div class="upload-title">{{ importing ? '正在导入…' : '点击选择或拖拽 Excel 文件到这里' }}</div>
                <div class="upload-note">选择文件后立即导入</div>
              </el-upload>
            </section>
          </div>

          <div class="field-guide">
            <h4>模板字段</h4>
            <div class="field-list">
              <div v-for="field in templateFields" :key="field.name" class="field-item">
                <strong>{{ field.name }}</strong>
                <span :class="field.required ? 'required' : 'optional'">{{ field.required ? '必填' : '选填' }}</span>
                <small>{{ field.note }}</small>
              </div>
            </div>
            <p class="field-footnote">学号、手机和初始密码列已设为文本格式，保留前导零。导入成功后，学生直接使用“学号或姓名＋填写的初始密码”登录，无需再次重置。已有账号会跳过，不修改原密码；请妥善保管含密码的文件。</p>
          </div>

          <div v-if="importResult" class="import-result" aria-live="polite">
            <el-alert
              :type="importResult.skipped ? 'warning' : 'success'"
              :title="`导入完成：共 ${importResult.total} 行，成功 ${importResult.success} 人，跳过 ${importResult.skipped} 行`"
              :closable="false"
              show-icon
            />
            <el-table v-if="importResult.skipped" :data="importResult.errors" size="small" max-height="280" class="error-table">
              <el-table-column prop="rowNo" label="Excel 行号" width="120" />
              <el-table-column prop="message" label="跳过原因" min-width="240" />
            </el-table>
            <el-button class="view-list" type="primary" link @click="showImportedStudents">查看学生列表</el-button>
          </div>
        </el-tab-pane>
      </el-tabs>
    </div>

    <el-dialog v-model="transferVisible" title="批量转班" width="min(500px,92vw)" :close-on-click-modal="false">
      <p>将选中的 {{ selected.length }} 位学生转入目标班级。新班级考试资格立即按新归属计算；已经开考的答卷保留历史身份和续答资格。</p>
      <el-select v-model="targetClassId" placeholder="目标班级" filterable><el-option v-for="c in classes.filter(c=>c.status===1)" :key="c.id" :value="c.id" :label="c.className" /></el-select>
      <template #footer><el-button :disabled="batchBusy" @click="transferVisible=false">取消</el-button><el-button type="primary" :loading="batchBusy" :disabled="!targetClassId || !selected.length" @click="transfer">确认转班</el-button></template>
    </el-dialog>
    <el-dialog v-model="visible" :title="form.id ? '编辑学生' : '新增学生'" width="min(520px, 92vw)">
      <el-form :model="form" label-width="80px">
        <el-form-item label="学号"><el-input v-model.trim="form.studentNo" maxlength="50" /></el-form-item>
        <el-form-item label="姓名"><el-input v-model.trim="form.name" maxlength="50" /></el-form-item>
        <el-form-item label="部门"><el-input v-model="form.department" /></el-form-item>
        <el-form-item label="班级" required><el-select v-model="form.classId" filterable style="width:100%" placeholder="请选择已建立的班级"><el-option v-for="c in classes.filter(c => c.status === 1)" :key="c.id" :label="c.className" :value="c.id" /></el-select></el-form-item>
        <el-form-item label="手机号" required><el-input v-model.trim="form.phone" maxlength="11" /></el-form-item>
        <el-form-item label="邮箱"><el-input v-model="form.email" /></el-form-item>
        <el-form-item label="密码"><el-input v-model="form.password" type="password" show-password maxlength="72" :placeholder="form.id ? '留空不修改，重置需 8–72 位' : '请输入 8–72 位初始密码'" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="visible=false">取消</el-button><el-button type="primary" :loading="saving" @click="save">保存</el-button></template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ElAlert, ElButton, ElDialog, ElForm, ElFormItem, ElInput, ElOption, ElPagination, ElSelect, ElTabPane, ElTable, ElTableColumn, ElTabs, ElUpload } from 'element-plus'
import AccountLifecycleActions from '../../components/AccountLifecycleActions.vue'
import BatchDeleteBar from '../../components/BatchDeleteBar.vue'
import { batchDeleteStudents, batchStatusStudents, batchTransferStudents } from '../../api'
const selected=ref([]), selectionTable=ref(null)

import { onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listClasses, pageStudents, saveStudent, removeStudent, importStudents, downloadStudentTemplate } from '../../api'
import { blobErrorMessage, downloadBlob } from '../../utils/download'

const route = useRoute()
const activeTab = ref('list')
const query = reactive({ page: 1, size: 10, keyword: '', className: route.query.className || '', classId: route.query.classId ? Number(route.query.classId) : null })
const classes = ref([])
const table = reactive({ records: [], total: 0 })
const visible = ref(false)
const saving = ref(false)
const tplLoading = ref(false)
const importing = ref(false)
const importResult = ref(null)
const templateFields = [
  { name: '学号', required: true, note: '唯一登录标识；也可用姓名登录，同名时请用学号' },
  { name: '姓名', required: true, note: '学生姓名' },
  { name: '部门', required: false, note: '所属部门' },
  { name: '班级', required: true, note: '已建立的班级名称' },
  { name: '手机', required: true, note: '11位手机号，按文本填写' },
  { name: '邮箱', required: false, note: '常用邮箱' },
  { name: '初始密码', required: true, note: '8–72位且UTF-8不超过72字节，按文本填写；学生凭此密码登录' }
]
const empty = () => ({ id: null, studentNo: '', name: '', department: '', classId: query.classId || null, className: '', phone: '', email: '', password: '' })
const form = reactive(empty())
const batchBusy=ref(false),deleteBusy=ref(false),transferVisible=ref(false),targetClassId=ref(null)
const listLoading=ref(false)
let loadVersion=0
function changePage(page){if(page!==query.page){query.page=page;load()}}
function changeSize(size){if(size!==query.size){query.size=size;query.page=1;load()}}
async function changeStatus(status){
  if(batchBusy.value||deleteBusy.value)return
  const ids=selected.value.map(r=>r.id),name=status===1?'启用':'停用'
  try{await ElMessageBox.confirm(`确认${name}选中的 ${ids.length} 位学生及登录账号？考试历史保留。`,`批量${name}`,{type:'warning'})}catch{return}
  batchBusy.value=true
  try{await batchStatusStudents(ids,status);ElMessage.success(`已${name}学生账号`);await load()}finally{batchBusy.value=false}
}
async function transfer(){
  if(batchBusy.value||!targetClassId.value)return
  batchBusy.value=true
  try{const res=await batchTransferStudents(selected.value.map(r=>r.id),targetClassId.value);ElMessage.success(`已转班 ${res.data.changedCount} 位学生`);transferVisible.value=false;await load()}finally{batchBusy.value=false}
}

async function load() {
  const version=++loadVersion
  listLoading.value=true
  selected.value=[]
  selectionTable.value?.clearSelection()
  try {
    const res = await pageStudents({...query})
    if(version!==loadVersion)return
    table.records = res.data.records
    table.total = res.data.total
    if (!table.records.length && query.page > 1) { query.page=Math.max(1,Math.ceil(table.total/query.size)); await load() }
  } finally {if(version===loadVersion)listLoading.value=false}
}
function search() {
  query.page = 1
  load()
}
function open(row) {
  Object.assign(form, empty(), row || {}, { password: '' })
  visible.value = true
}
async function save() {
  if (saving.value) return
  if (!form.studentNo || !form.name || !form.classId) return ElMessage.warning('请输入学号、姓名并选择班级')
  if (!/^1[3-9][0-9]{9}$/.test(form.phone)) return ElMessage.warning('请输入有效的11位手机号')
  if ((!form.id || form.password) && (form.password.length < 8 || form.password.length > 72)) return ElMessage.warning('密码需为 8–72 位')
  saving.value = true
  try {
    await saveStudent({ ...form })
    ElMessage.success('已保存')
    visible.value = false
    await load()
  } catch { /* 请求层已提示错误 */ } finally { saving.value = false }
}
async function remove(row) {
  try {
    await ElMessageBox.confirm(`删除学生 ${row.name}？已有考试记录的考生不能删除，可通过账号管理停用。`)
    await removeStudent(row.id)
    await load()
  } catch { /* 取消或服务器拒绝 */ }
}
async function onImport({ file }) {
  importing.value = true
  importResult.value = null
  try {
    const res = await importStudents(file)
    importResult.value = res.data
    load()
  } finally {
    importing.value = false
  }
}
async function downloadTemplate() {
  tplLoading.value = true
  try {
    const res = await downloadStudentTemplate()
    const error = await blobErrorMessage(res)
    if (error) return ElMessage.error(error)
    downloadBlob(res, '学生导入模板.xlsx')
  } finally {
    tplLoading.value = false
  }
}
function showImportedStudents() {
  activeTab.value = 'list'
  query.page = 1
  load()
}
onMounted(async () => { classes.value = (await listClasses()).data; await load() })
</script>

<style scoped>
.students-card { padding-top: 8px; }
.students-tabs :deep(.el-tabs__header) { margin-bottom: 22px; }
.students-tabs :deep(.el-tabs__item) { height: 48px; font-size: 15px; }
.list-filters { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 10px; }
.filter-input { width: 200px; }
.filter-class { width: 160px; }
.student-pagination { margin-top: 16px; justify-content: flex-end; }
.import-heading h3 { margin: 0; font-size: 20px; font-weight: 650; }
.import-heading p { color: var(--muted); margin: 6px 0 0; line-height: 1.6; }
.import-steps { display: grid; grid-template-columns: 1fr 1fr; gap: 16px; margin-top: 24px; }
.import-step { min-width: 0; border: 1px solid var(--line); border-radius: 10px; padding: 22px; }
.step-heading { display: flex; align-items: center; gap: 10px; }
.step-heading h4 { margin: 0; font-size: 16px; }
.step-number { display: inline-grid; place-items: center; width: 28px; height: 28px; border-radius: 8px; color: #fff; background: var(--accent); font-weight: 700; flex: none; }
.import-step p { min-height: 42px; color: var(--muted); font-size: 13px; line-height: 1.6; margin: 14px 0 18px; }
.student-upload { width: 100%; }
.student-upload :deep(.el-upload), .student-upload :deep(.el-upload-dragger) { width: 100%; }
.student-upload :deep(.el-upload-dragger) { padding: 20px 12px; }
.student-upload :deep(.el-upload-dragger:hover), .student-upload :deep(.el-upload-dragger:focus-visible) { border-color: var(--accent); }
.upload-title { color: var(--text); font-weight: 600; }
.upload-note { color: var(--muted); font-size: 12px; margin-top: 6px; }
.field-guide { border-top: 1px solid var(--line); margin-top: 24px; padding-top: 20px; }
.field-guide h4 { font-size: 15px; margin: 0 0 12px; }
.field-list { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; }
.field-item { min-width: 0; display: grid; grid-template-columns: auto 1fr; gap: 4px 8px; align-items: baseline; padding: 10px 12px; border: 1px solid var(--line); border-radius: 8px; }
.field-item strong { font-size: 13px; }
.field-item span { font-size: 12px; }
.field-item .required { color: #b42318; }
.field-item .optional { color: var(--muted); }
.field-item small { grid-column: 1 / -1; color: var(--muted); font-size: 12px; }
.field-footnote { color: var(--muted); font-size: 12px; line-height: 1.6; margin: 12px 0 0; }
.import-result { margin-top: 24px; }
.error-table { margin-top: 12px; }
.view-list { margin-top: 12px; }
@media (max-width: 760px) {
  .students-page .page-head { align-items: flex-start; }
  .import-steps { grid-template-columns: 1fr; }
  .import-step p { min-height: 0; }
  .field-list { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 480px) {
  .students-page .page-head { flex-direction: column; }
  .field-list { grid-template-columns: 1fr; }
  .filter-input, .filter-class { width: 100%; }
}
</style>
