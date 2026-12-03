<template>
  <div>
    <div class="page-head">
      <div><h2>账号管理</h2><p>管理角色、启停状态与密码；教师可用用户名或姓名登录，学生可用学号或姓名登录</p></div>
      <el-button type="primary" @click="open()">新建账号</el-button>
    </div>
    <div class="card" v-loading="statusBusy || loading" :element-loading-text="statusBusy ? '正在批量更新账号状态…' : '正在加载账号…'">
      <el-form inline>
        <el-input v-model="query.keyword" placeholder="用户名 / 姓名" clearable style="width:200px" />
        <el-select v-model="query.role" clearable placeholder="角色" style="width:140px">
          <el-option label="管理员" value="ADMIN" /><el-option label="教师" value="TEACHER" /><el-option label="学生" value="STUDENT" />
        </el-select>
        <el-select v-model="query.classId" clearable filterable placeholder="全部班级" style="width:180px"><el-option v-for="c in classes" :key="c.id" :label="c.className" :value="c.id" /></el-select>
        <el-button type="primary" @click="query.page=1; load()">查询</el-button>
      </el-form>
      <BatchDeleteBar :selected="selected" label="账号" :action="batchDeleteUsers" :disabled="statusBusy" @busy-change="deleteBusy=$event" @deleted="load">
        <el-button type="success" plain :disabled="statusBusy || deleteBusy || !selected.length || selected.length>200" @click="changeStatus(1)">批量启用</el-button>
        <el-button type="warning" plain :disabled="statusBusy || deleteBusy || !selected.length || selected.length>200" @click="changeStatus(0)">批量停用</el-button>
      </BatchDeleteBar>
      <el-table ref="selectionTable" row-key="id" @selection-change="selected=$event" :data="table.records">
        <el-table-column type="selection" width="48" :selectable="row => row.id !== userStore.user?.userId" />
        <el-table-column prop="username" label="用户名" />
        <el-table-column prop="realName" label="姓名" />
        <el-table-column prop="className" label="班级" />
        <el-table-column prop="studentNo" label="学号" />
        <el-table-column prop="phone" label="手机号" min-width="130" />
        <el-table-column label="角色" width="100">
          <template #default="{ row }">{{ roleText(row.role) }}</template>
        </el-table-column>
        <el-table-column label="状态" min-width="160"><template #default="{ row }">{{ row.deleted ? '已删除（数据保留）' : row.retired ? '已退役' : row.status === 1 ? '启用' : '停用' }}</template></el-table-column>
        <el-table-column label="操作" min-width="300">
          <template #default="{ row }"><el-button v-if="!row.retired" link type="primary" @click="open(row)">编辑</el-button><AccountLifecycleActions v-if="row.id!==userStore.user?.userId" type="users" :row="row" @changed="load"/></template>
        </el-table-column>
      </el-table>
      <el-pagination style="margin-top:12px" background layout="total, sizes, prev, pager, next" :page-sizes="[10, 50, 100, 200]" :page-size="query.size" @size-change="changeSize" :total="table.total" :current-page="query.page" @current-change="changePage" />
    </div>
    <el-dialog v-model="visible" :title="form.id ? '编辑账号' : '新建账号'" width="480px">
      <el-form :model="form" label-width="80px">
        <el-form-item label="用户名"><el-input v-model.trim="form.username" maxlength="50" :disabled="!!form.id" /></el-form-item>
        <el-form-item label="姓名"><el-input v-model.trim="form.realName" maxlength="50" /></el-form-item>
        <el-form-item label="角色">
          <el-select v-model="form.role" :disabled="originalRole === 'STUDENT'" style="width:100%">
            <el-option label="管理员" value="ADMIN" /><el-option label="教师" value="TEACHER" />
            <el-option v-if="originalRole === 'STUDENT'" label="学生" value="STUDENT" />
          </el-select>
        </el-form-item>
        <el-form-item label="密码"><el-input v-model="form.password" type="password" show-password maxlength="72" :placeholder="form.id ? '留空不修改，重置需 8–72 位' : '请输入 8–72 位初始密码'" /></el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="form.status" :active-value="1" :inactive-value="0" />
        </el-form-item>
      </el-form>
      <template #footer><el-button @click="visible=false">取消</el-button><el-button type="primary" :loading="saving" @click="save">保存</el-button></template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ElButton, ElDialog, ElForm, ElFormItem, ElInput, ElOption, ElPagination, ElSelect, ElSwitch, ElTable, ElTableColumn } from 'element-plus'
import AccountLifecycleActions from '../../components/AccountLifecycleActions.vue'
import BatchDeleteBar from '../../components/BatchDeleteBar.vue'
import { batchDeleteUsers } from '../../api'
const selected=ref([]), selectionTable=ref(null)

import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '../../stores/user'
const userStore=useUserStore()
import { batchStatusUsers, listClasses, pageUsers, saveUser } from '../../api'
const statusBusy=ref(false), deleteBusy=ref(false), loading=ref(false)

async function changeStatus(status) {
  if (statusBusy.value || deleteBusy.value || !selected.value.length || selected.value.length>200) return
  const rows=[...selected.value], action=status===1?'启用':'停用'
  const names=rows.slice(0,5).map(r=>r.username).join('、')
  statusBusy.value=true
  try {
    try {
      await ElMessageBox.confirm(`确定${action}选中的 ${rows.length} 个账号？${names}${rows.length>5?' 等':''}。${status===0?'停用后将无法登录，已有登录会话的后续请求也会被拒绝。':'启用后可正常登录。'}学生档案状态同步更新，考试与成绩记录保留。`, `批量${action}确认`, {type:'warning',confirmButtonText:`确认${action}`,cancelButtonText:'取消',closeOnClickModal:false})
    } catch { return }
    try {
      const res=await batchStatusUsers(rows.map(r=>r.id),status)
      ElMessage.success(`已${action} ${res.data.changedCount} 个账号，${res.data.unchangedCount} 个账号原已${action}`)
      await load()
    } catch(e) {
      await ElMessageBox.alert(e.response?.data?.message || e.message || '更新失败，请刷新后重试', `未完成批量${action}`, {type:'warning',confirmButtonText:'知道了'}).catch(()=>{})
    }
  } finally { statusBusy.value=false }
}

const query = reactive({ page: 1, size: 10, keyword: '', role: '', classId: null })
const classes = ref([])
const table = reactive({ records: [], total: 0 })
const visible = ref(false)
const saving = ref(false)
const originalRole = ref('')
const form = reactive({ id: null, username: '', realName: '', role: 'TEACHER', password: '', status: 1 })
const roleMap = { ADMIN: '管理员', TEACHER: '教师', STUDENT: '学生' }
const roleText = (role) => roleMap[role] || role

let loadVersion=0
function changePage(page) { if(page!==query.page) { query.page=page; load() } }
function changeSize(size) { if(size!==query.size) { query.size=size; query.page=1; load() } }
async function load() {
  const version=++loadVersion
  loading.value=true
  selected.value=[]
  selectionTable.value?.clearSelection()
  try {
    const res = await pageUsers({...query})
    if(version!==loadVersion) return
    table.records = res.data.records
    table.total = res.data.total
    if (!table.records.length && query.page > 1) { query.page=Math.max(1,Math.ceil(table.total/query.size)); await load() }
  } finally { if(version===loadVersion) loading.value=false }
}
function open(row) {
  originalRole.value = row?.role || ''
  Object.assign(form, { id: null, username: '', realName: '', role: 'TEACHER', password: '', status: 1, ...row, password: '' })
  visible.value = true
}
async function save() {
  if (saving.value) return
  if (!/^[A-Za-z0-9_.-]{3,50}$/.test(form.username) || !form.realName) return ElMessage.warning('请输入合法用户名及姓名')
  if ((!form.id || form.password) && (form.password.length < 8 || form.password.length > 72)) return ElMessage.warning('密码需为 8–72 位')
  saving.value = true
  try {
    await saveUser({ ...form })
    ElMessage.success('已保存，角色或停用变更由服务器即时校验')
    visible.value = false
    await load()
  } catch { /* 请求层已显示错误 */ } finally { saving.value = false }
}
onMounted(async () => { classes.value=(await listClasses()).data; await load() })
</script>
