<template>
  <main class="register-page">
    <section class="register-card">
      <img src="../../assets/brand-mark.svg" alt="" width="42" height="42" />
      <h1>注册考生账号</h1>
      <p>请选择所属班级，注册后可参加面向该班级发布的考试。教师与管理员账号由管理员创建。</p>
      <el-alert v-if="!registrationEnabled" title="自助注册未开放，请联系学校管理员按班级分配账号。" type="info" :closable="false" />
      <el-form v-if="registrationEnabled" ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent="submit">
        <el-form-item label="用户名" prop="username"><el-input v-model.trim="form.username" maxlength="50" autocomplete="username" placeholder="3–50 位字母、数字、下划线、点或短横线" /></el-form-item>
        <div class="fields">
          <el-form-item label="学号" prop="studentNo"><el-input v-model.trim="form.studentNo" maxlength="50" /></el-form-item>
          <el-form-item label="姓名" prop="realName"><el-input v-model.trim="form.realName" maxlength="50" autocomplete="name" /></el-form-item>
        </div>
        <div class="fields">
          <el-form-item label="班级" prop="classId"><el-select v-model="form.classId" filterable placeholder="选择所属班级" style="width:100%"><el-option v-for="c in classes" :key="c.id" :label="c.className" :value="c.id" /></el-select></el-form-item>
          <el-form-item label="院系（选填）"><el-input v-model.trim="form.department" maxlength="100" /></el-form-item>
        </div>
        <el-form-item label="手机号" prop="phone"><el-input v-model.trim="form.phone" maxlength="11" autocomplete="tel" /></el-form-item>
        <el-form-item label="密码" prop="password"><el-input v-model="form.password" type="password" show-password autocomplete="new-password" maxlength="72" placeholder="8–72 位" /></el-form-item>
        <el-form-item label="确认密码" prop="confirmPassword"><el-input v-model="form.confirmPassword" type="password" show-password autocomplete="new-password" maxlength="72" /></el-form-item>
        <el-button type="primary" native-type="submit" :loading="loading" style="width:100%">注册并登录</el-button>
      </el-form>
      <p class="login-link">已有账号？<router-link to="/login">返回登录</router-link></p>
    </section>
  </main>
</template>

<script setup>
import { ElAlert, ElButton, ElForm, ElFormItem, ElInput, ElOption, ElSelect } from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import { registrationClasses, authPolicy } from '../../api'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '../../stores/user'
const router = useRouter()
const user = useUserStore()
const formRef = ref()
const loading = ref(false)
const classes = ref([])
const registrationEnabled=ref(false)
onMounted(async () => { registrationEnabled.value=(await authPolicy()).data.registrationEnabled;if(registrationEnabled.value)classes.value=(await registrationClasses()).data })
const form = reactive({ username: '', studentNo: '', realName: '', classId: null, phone: '', department: '', password: '', confirmPassword: '' })
const rules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }, { pattern: /^[A-Za-z0-9_.-]{3,50}$/, message: '用户名需为 3–50 位字母、数字、下划线、点或短横线', trigger: 'blur' }],
  studentNo: [{ required: true, message: '请输入学号', trigger: 'blur' }],
  realName: [{ required: true, message: '请输入姓名', trigger: 'blur' }],
  classId: [{ required: true, message: '请选择所属班级', trigger: 'change' }],
  phone: [{ required: true, pattern: /^1[3-9][0-9]{9}$/, message: '请输入有效的11位手机号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }, { min: 8, max: 72, message: '密码需为 8–72 位', trigger: 'blur' }],
  confirmPassword: [{ validator: (_, value, callback) => callback(value && value === form.password ? undefined : new Error('两次输入的密码需一致')), trigger: 'blur' }]
}
async function submit() {
  if (loading.value || !await formRef.value.validate().catch(() => false)) return
  loading.value = true
  try {
    const { confirmPassword, ...payload } = form
    await user.register(payload)
    ElMessage.success('注册成功，欢迎进入考试平台')
    await router.replace('/student')
  } catch { /* 请求层已显示原因，保留输入供修正 */ } finally { loading.value = false }
}
</script>

<style scoped>
.register-page { min-height:100vh; padding:32px 20px; background:#eef3fb; display:grid; place-items:center; }
.register-card { width:min(100%,560px); background:#fff; padding:32px; border-radius:16px; border:1px solid #dbe4f0; box-shadow:0 16px 40px #173a6b0c; }
h1 { margin:14px 0 8px; color:#17234c; font-size:27px; }
p { color:#657392; font-size:14px; line-height:1.7; }
.fields { display:grid; grid-template-columns:1fr 1fr; gap:16px; }
.login-link { text-align:center; margin:22px 0 0; }
a { color:#175de6; }
@media(max-width:520px) { .register-card { padding:24px; } .fields { display:block; } }
</style>
