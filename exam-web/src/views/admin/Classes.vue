<template>
  <div>
    <div class="page-head"><div><h2>班级管理</h2><p>先建立班级，再添加该班学生账户；考试按班级开放</p></div><el-button type="primary" @click="open()">新建班级</el-button></div>
    <div class="card">
      <BatchDeleteBar :selected="selected" label="班级" :action="batchDeleteClasses" @deleted="load" hint="表头可全选列表" />
      <el-table ref="selectionTable" row-key="id" @selection-change="selected=$event" :data="classes" empty-text="暂无班级，请先新建班级">
        <el-table-column type="selection" width="48" :selectable="row=>row.manageable"/>
        <el-table-column prop="className" label="班级名称" min-width="180" />
        <el-table-column prop="managerName" label="负责人" min-width="130"/>
        <el-table-column prop="studentCount" label="学生人数" width="120" />
        <el-table-column label="状态" width="100"><template #default="{ row }">{{ row.status === 1 ? '启用' : '停用' }}</template></el-table-column>
        <el-table-column label="操作" min-width="180"><template #default="{ row }"><el-button link type="primary" @click="$router.push({ path:'/admin/students', query:{ classId:row.id } })">管理学生账户</el-button><el-button v-if="row.manageable" link @click="open(row)">编辑班级</el-button></template></el-table-column>
      </el-table>
    </div>
    <el-dialog v-model="visible" :title="form.id ? '编辑班级' : '新建班级'" width="min(480px, 92vw)">
      <el-form label-width="90px"><el-form-item label="班级名称" required><el-input v-model.trim="form.className" maxlength="100" /></el-form-item><el-form-item v-if="isAdmin" label="负责人"><el-select v-model="form.managedBy" filterable clearable><el-option v-for="u in targets" :key="u.id" :value="u.id" :label="`${u.real_name} (${u.username})`"/></el-select></el-form-item><el-form-item label="状态"><el-switch v-model="form.status" :active-value="1" :inactive-value="0" /></el-form-item></el-form>
      <p>教师仅可管理自己负责的班级，旧班级需管理员先分配负责人。已有学生或实时考试关联的班级不能停用。更名会同步学生档案，历史答卷保留开考时的班级名称。</p>
      <template #footer><el-button @click="visible=false">取消</el-button><el-button type="primary" :loading="saving" @click="save">保存</el-button></template>
    </el-dialog>
  </div>
</template>
<script setup>
import { ElButton, ElDialog, ElForm, ElFormItem, ElInput, ElSelect,ElOption, ElSwitch, ElTable, ElTableColumn } from 'element-plus'
import BatchDeleteBar from '../../components/BatchDeleteBar.vue'
import { batchDeleteClasses } from '../../api'
const selected=ref([]), selectionTable=ref(null)

import { onMounted, reactive, ref,computed } from 'vue'
import { ElMessage } from 'element-plus'
import { listClasses, saveClass,transferTargets } from '../../api'
import { useUserStore } from '../../stores/user'
const userStore=useUserStore(),isAdmin=computed(()=>userStore.user?.role==='ADMIN'),targets=ref([])
const classes=ref([]), visible=ref(false), saving=ref(false)
const form=reactive({ id:null, className:'', status:1,managedBy:null })
async function load() { selected.value=[]; selectionTable.value?.clearSelection(); classes.value=(await listClasses()).data }
function open(row) { Object.assign(form,{id:null,className:'',status:1,managedBy:null},row||{}); visible.value=true }
async function save() {
  if(saving.value) return
  if(!form.className) return ElMessage.warning('请输入班级名称')
  saving.value=true
  try { await saveClass({...form}); visible.value=false; ElMessage.success('班级已保存'); await load() } finally { saving.value=false }
}
onMounted(async()=>{await load();if(isAdmin.value)targets.value=(await transferTargets()).data})
</script>
