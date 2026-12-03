<template>
  <span class="lifecycle-actions">
    <el-button link @click="references">引用</el-button>
    <CascadeCleanup v-if="type==='exams' && isAdmin" type="exams" :ids="[id]" link @changed="emit('changed')"/>
    <el-button v-if="type!=='exams'" link type="primary" @click="run('copy')">复制</el-button>
    <template v-if="type!=='exams' && Number(status)!==0">
      <el-button link type="warning" @click="run(Number(status)===1?'retire':'enable')">{{ Number(status)===1?'停用':'启用' }}</el-button>
      <el-button link type="danger" @click="run('trash')">移入回收站</el-button>
    </template>
    <el-button v-if="type==='exams' && status==='ARCHIVED'" link type="danger" @click="run('trash')">移入回收站</el-button>
    <template v-if="type==='exams'?status==='DELETED':Number(status)===0">
      <el-button link type="success" @click="run('restore')">恢复</el-button>
      <el-button v-if="isAdmin && type!=='exams'" link type="danger" @click="run('purge')">彻底清理</el-button>
    </template>
  </span>
  <el-dialog append-to-body v-model="visible" title="引用关系与处理方式" width="min(780px,94vw)">
    <p>{{ detail?.policy }}</p>
    <p v-if="detail?.answerRecords!==undefined">答卷数：{{ detail.answerRecords }}。移入回收站保留成绩并可恢复；管理员可通过“一键清理关联”备份后彻底销毁。</p>
    <el-table :data="detail?.exams || []"><el-table-column prop="id" label="考试 ID" width="90"/><el-table-column prop="exam_name" label="考试"/><el-table-column prop="status" label="状态" width="130"/></el-table>
    <el-table v-if="detail?.papers" :data="detail.papers"><el-table-column prop="id" label="试卷 ID" width="90"/><el-table-column prop="paper_name" label="试卷"/><el-table-column label="状态" width="130"><template #default="{row}">{{ ['回收站','启用','停用'][row.status] }}</template></el-table-column></el-table>
    <template #footer><el-button @click="visible=false">关闭</el-button></template>
  </el-dialog>
</template>
<script setup>
import { computed,ref } from 'vue'
import { ElButton,ElDialog,ElTable,ElTableColumn,ElMessage,ElMessageBox } from 'element-plus'
import { useRouter } from 'vue-router'
import { useUserStore } from '../stores/user'
import CascadeCleanup from './CascadeCleanup.vue'
import { lifecycleReferences,lifecycleAction,lifecyclePurge,paperPurgePreview } from '../api'
const props=defineProps({type:String,id:Number,status:[String,Number],title:String})
const emit=defineEmits(['changed']), router=useRouter(),store=useUserStore()
const isAdmin=computed(()=>store.user?.role==='ADMIN'),visible=ref(false),detail=ref(null),busy=ref(false)
async function references(){try{detail.value=(await lifecycleReferences(props.type,props.id)).data;visible.value=true}catch{/* request layer displays errors */}}
async function run(action){
  if(busy.value)return
  busy.value=true
  try{
    if(action==='purge'){
      const preview=props.type==='papers'?(await paperPurgePreview(props.id)).data:null
      const scope=preview?`本次将同步清理 ${preview.deleteCopiedQuestionCount} 道专属题目副本，保留 ${preview.retainedQuestionCount} 道普通、共享、公开或无法确认来源的题目。${preview.policy} `:''
      const {value}=await ElMessageBox.prompt(scope+'彻底清理仅对无历史依赖的回收站资源开放；已有答卷的考试始终保留。服务器先保存备份，成功后不可一键恢复。请输入完整资源名称/题干确认：','彻底清理确认',{inputType:'textarea',confirmButtonText:'备份并彻底清理',type:'warning',closeOnClickModal:false})
      const res=await lifecyclePurge(props.type,props.id,value)
      ElMessage.success(`已清理${preview?`，同步清理 ${res.data.deleteCopiedQuestionCount} 道副本，保留 ${res.data.retainedQuestionCount} 道题目`:''}，服务器备份编号：${res.data.backupId}`)
    }else{
      const text={retire:'停用后不再用于新组卷/新考试，历史答卷内容保留。',enable:'重新启用供后续使用；试卷内题目必须有效。',trash:'移入回收站后可恢复，历史答卷保留，不会物理删除。未结束的已发布考试会阻止此操作。',restore:props.type==='exams'?'恢复到已归档列表，历史成绩保留。':'恢复为停用状态，核对内容后可再启用。',copy:'复制为独立的新版本；试卷中的题目也会复制，后续修改不影响历史考试。'}[action]
      await ElMessageBox.confirm(text,'资源操作确认',{type:'warning',closeOnClickModal:false})
      const res=await lifecycleAction(props.type,props.id,action)
      if(action==='copy'){router.push(`/admin/${props.type}/edit/${res.data}`);return}
      ElMessage.success('操作完成')
    }
    emit('changed')
  }catch{/* cancellation or displayed API error */}finally{busy.value=false}
}
</script>
<style scoped>.lifecycle-actions{display:inline-flex;flex-wrap:wrap;gap:6px}.lifecycle-actions :deep(.el-button){margin-left:0}</style>
