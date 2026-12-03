<template>
  <div class="batch-delete-bar">
    <slot />
    <el-button type="danger" plain :disabled="disabled || busy || !selected.length || selected.length>200" :loading="working && !visible" @click="preview">批量删除</el-button>
    <CascadeCleanup v-if="objectType==='classes'" :type="objectType" :ids="selected.map(r=>r.id)" :disabled="disabled || busy" @changed="emit('deleted')"/>
    <span>已选 {{ selected.length }} 项；{{ hint }}，每次最多 200 项</span>
  </div>
  <el-dialog append-to-body v-model="visible" :title="done ? '批量删除结果' : '删除预检'" width="min(1050px,96vw)" :close-on-click-modal="false" :close-on-press-escape="!working" :show-close="!working" @closed="release">
    <el-alert :title="impact" type="warning" :closable="false" show-icon />
    <p role="status">{{ summary }}。预检仅供参考，执行时会重新检查关联关系。</p>
    <div class="preview-actions">
      <el-button v-if="!done" :disabled="working || !eligible.length" @click="keepEligible">仅保留可删除项</el-button>
      <el-button v-if="blocked.length && objectType!=='classes'" type="warning" :disabled="working" @click="disableBlocked">将受保护{{ label }}改为停用</el-button>
      <el-button :disabled="working || !report?.items?.length" @click="download">下载逐项明细</el-button>
    </div>
    <el-table :data="report?.items || []" max-height="410" row-key="id" empty-text="暂无预检记录">
      <el-table-column prop="label" :label="label" min-width="170" show-overflow-tooltip />
      <el-table-column label="状态" width="100"><template #default="{row}"><el-tag :type="row.status==='ELIGIBLE'||row.status==='DELETED'?'success':'warning'">{{ statusText[row.status] || row.status }}</el-tag></template></el-table-column>
      <el-table-column label="关联摘要" min-width="200"><template #default="{row}">{{ dependencies(row) || '无关联记录' }}</template></el-table-column>
      <el-table-column prop="reason" label="说明" min-width="260" />
      <el-table-column v-if="objectType==='classes'" label="处理入口" width="140"><template #default="{row}"><el-button link type="primary" :disabled="working" @click="manageClass(row)">查看学生 / 转班</el-button></template></el-table-column>
    </el-table>
    <p class="retention">删除账号或学生登录账号只关闭登录并保留历史身份，题目、试卷、考试、图片、班级关系、答卷与成绩全部保留，由管理员继续管理；原作者不会被覆盖。可通过“恢复身份”恢复为停用账号。</p>
    <template #footer>
      <el-button :disabled="working" @click="visible=false">关闭</el-button>
      <el-button v-if="!done" :disabled="working || !eligible.length || blocked.length>0" @click="execute(true)">整批删除</el-button>
      <el-button v-if="!done" type="danger" :disabled="working || !eligible.length" :loading="working" @click="execute(false)">仅删除可删项（{{ eligible.length }}）</el-button>
      <el-button v-if="done && report?.items.some(r=>r.status==='FAILED')" type="primary" :disabled="working" @click="retry">仅重试失败项</el-button>
    </template>
  </el-dialog>
</template>
<script setup>
import { ElAlert, ElButton, ElDialog, ElTable, ElTableColumn, ElTag } from 'element-plus'
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { previewBatchDelete, executeBatchDelete, batchStatusUsers, batchStatusStudents } from '../api'
import { downloadBlob } from '../utils/download'
import CascadeCleanup from './CascadeCleanup.vue'
const props=defineProps({disabled:{type:Boolean,default:false},selected:{type:Array,required:true},label:{type:String,required:true},action:{type:Function,required:true},hint:{type:String,default:'表头可全选当前页'}})
const emit=defineEmits(['deleted','busy-change']),router=useRouter()
const busy=ref(false),working=ref(false),visible=ref(false),done=ref(false),report=ref(null)
const objectType=computed(()=>({'账号':'users','学生':'students','班级':'classes'}[props.label]))
const eligible=computed(()=>report.value?.items.filter(r=>r.status==='ELIGIBLE') || [])
const blocked=computed(()=>report.value?.items.filter(r=>r.status==='BLOCKED') || [])
const statusText={ELIGIBLE:'可删除',BLOCKED:'受保护',MISSING:'已不存在',DELETED:'已删除',SKIPPED:'已跳过',FAILED:'失败',DISABLED:'已停用'}
const impact=computed(()=>objectType.value==='classes'?'仅删除无学生且无实时考试关联的班级。可先转班，并归档考试释放名单；历史快照保留。':'删除账号后立即禁止登录，账号标记为“已删除（数据保留）”。该账号的教学内容、头像、学生档案、原学号、班级关系、考试名单、答卷、成绩、阅卷人和操作日志全部保留；不进行关联清理。')
const summary=computed(()=>`共 ${report.value?.items.length || 0} 项：`+Object.entries(statusText).map(([key,label])=>`${label} ${report.value?.items.filter(r=>r.status===key).length || 0}`).join('，'))
function dependencies(row){return Object.entries(row.dependencies || {}).map(([key,n])=>`${key} ${n}`).join('；')}
function release(){busy.value=false;emit('busy-change',false)}
async function preview(){
  if(props.disabled||busy.value||!props.selected.length||props.selected.length>200)return
  busy.value=true;working.value=true;emit('busy-change',true)
  try {report.value=(await previewBatchDelete(objectType.value,props.selected.map(r=>r.id))).data;done.value=false;visible.value=true}
  catch(e){ElMessage.error(e.response?.data?.message || e.message || '预检失败');release()}
  finally{working.value=false}
}
function keepEligible(){report.value.items=[...eligible.value]}
async function execute(atomic){
  if(working.value)return
  const ids=report.value.items.map(r=>r.id),count=eligible.value.length
  const message=objectType.value==='classes'?`将删除 ${count} 个空班级，受保护和已不存在的记录保留或跳过。确认继续？`:`将关闭 ${count} 个${props.label}的登录并标记为已删除。账号下全部内容、学生档案、班级关系、答卷和成绩保留，可恢复身份。确认继续？`
  try {await ElMessageBox.confirm(message,'确认删除',{type:'warning',confirmButtonText:objectType.value==='classes'?'确认删除':'删除账号并保留全部数据',cancelButtonText:'取消',closeOnClickModal:false})}catch{return}
  working.value=true
  try {
    if(atomic){await props.action(ids);report.value.items.forEach(r=>{r.status='DELETED';r.reason=objectType.value==='classes'?'已删除':'账号已删除，全部数据保留'})}
    else report.value=(await executeBatchDelete(objectType.value,ids)).data
    done.value=true;emit('deleted');ElMessage.success('处理完成，请查看逐项结果')
  }catch(e){await ElMessageBox.alert(e.response?.data?.message || e.message || '处理失败，请重新预检','未完成删除',{type:'warning'}).catch(()=>{})}
  finally{working.value=false}
}
async function disableBlocked(){
  const targets=blocked.value.filter(r=>!r.reason?.includes('当前登录管理员'))
  if(!targets.length)return ElMessage.warning('没有可停用的受保护记录')
  try{await ElMessageBox.confirm(`停用这 ${targets.length} 个受保护${props.label}及其登录账号？考试、答卷和成绩保留，后续登录请求将被拒绝。`,'改为停用',{type:'warning',confirmButtonText:'确认停用',cancelButtonText:'取消'})}catch{return}
  working.value=true
  try {await (objectType.value==='users'?batchStatusUsers:batchStatusStudents)(targets.map(r=>r.id),0);targets.forEach(r=>{r.status='DISABLED';r.reason='已停用，历史记录保留'});emit('deleted');ElMessage.success('已停用受保护记录')}
  catch(e){ElMessage.error(e.response?.data?.message || e.message || '停用失败')}
  finally{working.value=false}
}
async function retry(){working.value=true;try{report.value=(await executeBatchDelete(objectType.value,report.value.items.filter(r=>r.status==='FAILED').map(r=>r.id))).data;emit('deleted')}finally{working.value=false}}
function manageClass(row){visible.value=false;router.push({path:'/admin/students',query:{classId:row.id}})}
function download(){
  const cell=value=>'"'+String(value??'').replace(/^[=+@\-\t\r]/,"'$&").replaceAll('"','""')+'"'
  const rows=[['编号',props.label,'状态','关联摘要','说明'],...report.value.items.map(r=>[r.id,r.label,statusText[r.status],dependencies(r),r.reason])]
  downloadBlob(new Blob(['\uFEFF'+rows.map(r=>r.map(cell).join(',')).join('\r\n')],{type:'text/csv;charset=utf-8'}),`批量删除明细-${report.value.batchId}.csv`)
}
</script>
<style scoped>
.batch-delete-bar,.preview-actions{display:flex;align-items:center;gap:12px;flex-wrap:wrap;margin:12px 0}
.batch-delete-bar span,.retention{color:var(--muted);font-size:13px;line-height:1.8}
</style>
