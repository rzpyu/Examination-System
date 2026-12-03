<template>
  <el-button v-if="!row.retired" link type="warning" @click="open('retire')">退役</el-button>
  <el-button v-if="isAdmin && row.retired && type==='users'" link type="success" @click="open('restore-retired')">恢复身份</el-button>
  <el-button v-if="isAdmin && type==='users' && row.role!=='STUDENT'" link @click="open('transfer-content')">移交内容</el-button>
  <el-button v-if="!row.retired" link type="danger" :disabled="busy" @click="removeAccount">删除账号</el-button>
  <el-dialog append-to-body v-model="visible" :title="titles[action]" width="min(560px,94vw)" :close-on-click-modal="false">
    <p v-if="action==='retire'">退役会停用账号并释放原登录名、学号，学生将移出当前班级。历史答卷、成绩、阅卷人身份和审计保留；原登录会话立即失效。教学内容可先移交；正在进行的考试会阻止退役。</p>
    <p v-if="action==='transfer-content'">将知识点、题目（含回收站）、试卷、考试及班级负责人整体移交。历史阅卷人保持不变。</p>
    <p v-if="action==='restore-retired'">恢复为停用账号，核对并重置密码后再启用；若原登录名已复用，请填写新名称。保留数据删除的学生保持原学号和原班级；退役学生必须指定班级。</p>
    <el-form label-position="top">
      <el-form-item v-if="action==='retire'" :label="`请输入当前登录名/学号 ${login} 确认`"><el-input v-model="form.confirmation"/></el-form-item>
      <el-form-item v-if="action==='restore-retired'" label="恢复登录名（可不填，尝试使用原名）"><el-input v-model="form.username" maxlength="50"/></el-form-item>
      <el-form-item v-if="action==='restore-retired' && row.role==='STUDENT' && !row.deleted" label="恢复班级"><el-select v-model="form.classId" filterable><el-option v-for="c in classes.filter(c=>c.status===1)" :key="c.id" :value="c.id" :label="c.className"/></el-select></el-form-item>
      <el-form-item v-if="action==='transfer-content'" label="接收教师/管理员"><el-select v-model="form.targetUserId" filterable><el-option v-for="u in targets.filter(u=>u.id!==row.id)" :key="u.id" :value="u.id" :label="`${u.real_name} (${u.username})`"/></el-select></el-form-item>
    </el-form>
    <template #footer><el-button @click="visible=false">取消</el-button><el-button type="warning" :loading="busy" @click="submit">确认{{ titles[action] }}</el-button></template>
  </el-dialog>
</template>
<script setup>
import { computed,reactive,ref } from 'vue'
import { ElButton,ElDialog,ElForm,ElFormItem,ElInput,ElSelect,ElOption,ElMessage,ElMessageBox } from 'element-plus'
import { useUserStore } from '../stores/user'
import { accountLifecycle,transferTargets,listClasses,batchDeleteUsers,batchDeleteStudents } from '../api'
const props=defineProps({type:{type:String,default:'users'},row:Object}),emit=defineEmits(['changed'])
const store=useUserStore(),isAdmin=computed(()=>store.user?.role==='ADMIN'),login=computed(()=>props.row.username||props.row.studentNo)
const visible=ref(false),busy=ref(false),action=ref('retire'),targets=ref([]),classes=ref([])
const form=reactive({confirmation:'',username:'',targetUserId:null,classId:null}),titles={retire:'退役账号','restore-retired':'恢复身份','transfer-content':'移交内容'}
async function open(a){try{action.value=a;Object.assign(form,{confirmation:'',username:'',targetUserId:null,classId:null});if(a==='transfer-content')targets.value=(await transferTargets()).data;if(a==='restore-retired')classes.value=(await listClasses()).data;visible.value=true}catch{/* displayed error */}}
async function submit(){if(busy.value)return;if(action.value==='retire'&&form.confirmation!==login.value)return ElMessage.warning('请输入完整当前登录名/学号');busy.value=true;try{await accountLifecycle(props.type,props.row.id,action.value,{...form});ElMessage.success('操作完成，历史记录保留');visible.value=false;emit('changed')}catch{/* displayed error */}finally{busy.value=false}}
async function removeAccount(){
  if(busy.value)return
  busy.value=true
  try{
    try{await ElMessageBox.confirm('删除后立即禁止该账号登录，全部教学内容、原作者、学生档案、学号、班级关系、图片、答卷和成绩保留，由管理员继续管理，可恢复身份。','删除账号（保留全部数据）',{type:'warning',confirmButtonText:'删除并保留全部数据',cancelButtonText:'取消',closeOnClickModal:false})}catch{return}
    await (props.type==='users'?batchDeleteUsers:batchDeleteStudents)([props.row.id])
    ElMessage.success('账号已删除，全部数据保留');emit('changed')
  }catch{/* 请求层显示错误 */}finally{busy.value=false}
}
</script>
