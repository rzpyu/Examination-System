<template>
  <el-button v-if="isAdmin" type="danger" :link="link" :plain="!link" :disabled="disabled || !ids.length || ids.length>200 || loading" @click="preview">一键清理关联</el-button>
  <el-dialog append-to-body class="cleanup-dialog" top="5vh" v-model="visible" :title="result?.completed ? '关联清理完成' : '彻底销毁关联数据 · 预检'" width="min(860px,94vw)" :close-on-click-modal="false" :close-on-press-escape="!working" :show-close="!working" @closed="closed">
    <el-alert title="答卷和成绩将永久删除，仅备份可用于人工恢复。请核对下方范围。" type="error" show-icon :closable="false"/>
    <p class="policy">{{ result?.policy }}</p>
    <el-alert v-if="type==='knowledge'" title="注意：关联的整场考试及全部考生成绩会删除，包括混合其他章节出题的考试。学生账号和班级保留。" type="error" :closable="false" show-icon/>
    <p>所选对象：{{ result?.roots?.join('；') }}</p>
    <el-table :data="result?.items || []" max-height="280"><el-table-column prop="type" label="关联数据"/><el-table-column prop="deleted" label="删除数量" width="120"/><el-table-column prop="updated" label="更新数量" width="120"/></el-table>
    <p v-if="result?.recalculatedStudents">同时重算 {{ result.recalculatedStudents }} 名保留学生的学情统计。</p>
    <el-collapse v-if="result?.scopeCount"><el-collapse-item :title="`将删除的班级、考试及独占内容 ${result.scopeCount} 项（展示前 200 项）`"><el-table :data="result.scope" max-height="220"><el-table-column prop="type" label="类型" width="100"/><el-table-column prop="id" label="ID" width="70"/><el-table-column prop="name" label="名称 / 题干" show-overflow-tooltip/></el-table></el-collapse-item></el-collapse>
    <el-collapse v-if="result?.preserved?.length"><el-collapse-item :title="`保留共享内容 ${result.preserved.length} 项（展开查看）`"><el-table :data="result.preserved" max-height="220"><el-table-column prop="type" label="类型" width="110"/><el-table-column prop="id" label="ID" width="70"/><el-table-column prop="name" label="名称" show-overflow-tooltip/><el-table-column prop="reason" label="保留原因" min-width="220"/></el-table></el-collapse-item></el-collapse>
    <el-alert v-for="reason in result?.blockers || []" :key="reason" :title="reason" type="warning" :closable="false"/>
    <template v-if="result?.completed"><el-alert title="服务器备份已保存，数据库关联清理完成。操作审计保留。" type="success" :closable="false"/><p class="receipt">备份编号：{{ result.backupId }}<br>SHA-256：{{ result.backupSha256 }}</p></template>
    <el-form v-else label-position="top" @submit.prevent="execute"><el-form-item :label="`请输入「${result?.confirmation || ''}」确认`"><el-input v-model="confirmation" :disabled="working || !result?.canExecute" autocomplete="off"/></el-form-item></el-form>
    <p v-if="error" role="alert" class="error">{{ error }}；请重新预检后再确认。</p>
    <template #footer><el-button :disabled="working" @click="visible=false">关闭</el-button><el-button v-if="!result?.completed" :loading="loading && !working" :disabled="working" @click="preview">重新预检</el-button><el-button v-if="!result?.completed" type="danger" :loading="working" :disabled="working || loading || !!error || !result?.canExecute || confirmation!==result?.confirmation" @click="execute">备份并彻底销毁</el-button></template>
  </el-dialog>
</template>
<script setup>
import { computed,ref } from 'vue'
import { ElButton,ElDialog,ElAlert,ElTable,ElTableColumn,ElForm,ElFormItem,ElInput,ElCollapse,ElCollapseItem } from 'element-plus'
import { cleanupPreview,cleanupExecute } from '../api'
import { useUserStore } from '../stores/user'
const props=defineProps({type:String,ids:{type:Array,required:true},link:Boolean,disabled:Boolean}),emit=defineEmits(['changed'])
const store=useUserStore(),isAdmin=computed(()=>store.user?.role==='ADMIN')
const visible=ref(false),loading=ref(false),working=ref(false),result=ref(null),confirmation=ref(''),error=ref(''),plannedIds=ref([])
async function preview(){
  if(working.value || loading.value || !props.ids.length)return
  loading.value=true;error.value='';confirmation.value=''
  try{plannedIds.value=[...props.ids];result.value=(await cleanupPreview(props.type,plannedIds.value)).data;visible.value=true}
  catch(e){error.value=e.response?.data?.message || '预检失败';visible.value=true;result.value=null}
  finally{loading.value=false}
}
async function execute(){
  if(working.value || loading.value || !result.value?.canExecute || confirmation.value!==result.value.confirmation)return
  working.value=true;error.value=''
  try{result.value=(await cleanupExecute(props.type,{ids:plannedIds.value,planToken:result.value.planToken,confirmation:confirmation.value})).data}
  catch(e){error.value=e.response?.data?.message || '清理请求未能完成，请核对列表和操作日志后重新预检';result.value.canExecute=false}
  finally{working.value=false}
}
function closed(){if(result.value?.completed){emit('changed');result.value=null}}
</script>
<style scoped>.policy{font-size:13px;line-height:1.8;color:var(--muted)}.error{color:#c45656}.receipt{overflow-wrap:anywhere;font-size:13px;line-height:1.8}</style>
<style>.cleanup-dialog{max-height:90vh;display:flex;flex-direction:column}.cleanup-dialog .el-dialog__body{overflow-y:auto}.cleanup-dialog .el-dialog__header,.cleanup-dialog .el-dialog__footer{flex-shrink:0}</style>
