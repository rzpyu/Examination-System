<template>
  <main class="login-page">
    <section class="story" aria-labelledby="story-title">
      <div class="story-art" aria-hidden="true"></div>
      <div class="story-shade" aria-hidden="true"></div>
      <div class="story-content">
        <div class="brand">
          <img src="../../assets/brand-mark.svg" alt="" />
          <span>教学考试平台</span>
        </div>
        <div class="story-message">
          <h1 id="story-title">让每一次考试，<br />都看见进步。</h1>
          <p>从组卷、作答到阅卷分析，让教学反馈更清楚。</p>
        </div>
        <div class="story-steps" aria-label="平台流程">
          <span>组织考试</span>
          <span class="step-line" aria-hidden="true"></span>
          <span>在线作答</span>
          <span class="step-line" aria-hidden="true"></span>
          <span>分析学情</span>
        </div>
      </div>
    </section>

    <section class="access" aria-labelledby="login-title">
      <div class="access-inner">
        <div class="form-heading">
          <span class="heading-rule" aria-hidden="true"></span>
          <h2 id="login-title">欢迎回来</h2>
          <p>使用学校分配或已注册的账号登录，继续你的考试工作。</p>
        </div>
        <el-form class="login-form" :model="form" label-position="top" @submit.prevent="onSubmit">
          <el-form-item label="用户名 / 学号 / 姓名">
            <el-input
              v-model="form.username"
              size="large"
              placeholder="请输入用户名或学号，也可输入姓名"
              autocomplete="username"
              autofocus
            />
          </el-form-item>
          <el-form-item label="密码">
            <el-input
              v-model="form.password"
              size="large"
              type="password"
              show-password
              placeholder="请输入密码"
              autocomplete="current-password"
            />
          </el-form-item>
          <el-button class="submit-button" type="primary" size="large" native-type="submit" :loading="loading">
            登录平台
          </el-button>
        </el-form>
        <p v-if="registrationEnabled" class="help-text">还没有考生账号？<router-link to="/register">注册考生账号</router-link></p>
        <p v-else class="help-text">考生账号由学校管理员按班级分配。</p>
        <p class="help-text">学生可用学号或姓名，教师可用用户名或姓名，均需输入密码；同名时请使用学号或用户名。</p>
        <p class="help-text">忘记密码？请联系学校管理员重置。</p>
      </div>
      <p class="access-footer">教学考试平台 · 为清晰的教学反馈而设计</p>
    </section>
  </main>
</template>

<script setup>
import { ElButton, ElForm, ElFormItem, ElInput } from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import { authPolicy } from '../../api'
import { ElMessage } from 'element-plus'
import { useRouter } from 'vue-router'
import { useUserStore } from '../../stores/user'

const router = useRouter()
const store = useUserStore()
const loading = ref(false)
const registrationEnabled=ref(false)
onMounted(async()=>{try{registrationEnabled.value=(await authPolicy()).data.registrationEnabled}catch{}})
const form = reactive({ username: '', password: '' })

async function onSubmit() {
  if (loading.value) return
  form.username = form.username.trim()
  if (!form.username || !form.password) {
    ElMessage.warning('请输入用户名、学号或姓名，并填写密码')
    return
  }
  loading.value = true
  try {
    const user = await store.login(form)
    await router.push(user.role === 'STUDENT' ? '/student' : '/admin')
  } catch (error) {
    // 401由请求层清理失效身份，登录页负责展示失败原因并保留输入。
    if(error.response?.status===401)ElMessage.error(error.response?.data?.message || '登录失败，请检查账号和密码')
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-page {
  min-height: 100vh;
  display: grid;
  grid-template-columns: minmax(0, 1.16fr) minmax(430px, 0.84fr);
  background: #fff;
}
.story {
  position: relative;
  min-height: 650px;
  overflow: hidden;
  color: #fff;
  background: #1160e7;
}
.story-art,
.story-shade { position: absolute; inset: 0; }
.story-art {
  background: url('../../assets/welcome-hero.webp') 54% center / cover no-repeat;
}
.story-shade {
  background: linear-gradient(90deg, rgba(7, 35, 111, 0.58) 0%, rgba(8, 47, 151, 0.20) 52%, transparent 100%);
}
.story-content {
  position: relative;
  z-index: 1;
  min-height: 100%;
  padding: clamp(30px, 4vw, 60px);
  display: flex;
  flex-direction: column;
}
.brand {
  display: inline-flex;
  align-items: center;
  gap: 12px;
  font-size: 17px;
  font-weight: 700;
  letter-spacing: 0.015em;
}
.brand img { width: 42px; height: 42px; }
.story-message { margin-top: clamp(78px, 14vh, 150px); max-width: 530px; }
.story-message h1 {
  margin: 0;
  font-size: clamp(38px, 3.5vw, 58px);
  line-height: 1.22;
  letter-spacing: -0.045em;
  font-weight: 750;
  text-wrap: balance;
}
.story-message p {
  margin: 24px 0 0;
  max-width: 430px;
  color: rgba(255, 255, 255, 0.93);
  font-size: 17px;
  line-height: 1.7;
}
.story-steps {
  margin-top: auto;
  display: flex;
  align-items: center;
  gap: 14px;
  padding-top: 40px;
  font-size: 13px;
  font-weight: 600;
  color: rgba(255, 255, 255, 0.93);
}
.step-line { width: 28px; height: 1px; background: rgba(255, 255, 255, 0.55); }
.access {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 48px clamp(28px, 5vw, 88px) 24px;
}
.access-inner { width: min(100%, 390px); margin: auto 0; }
.form-heading { margin-bottom: 36px; }
.heading-rule { display: block; width: 36px; height: 4px; border-radius: 9px; background: #f28b41; margin-bottom: 25px; }
.form-heading h2 { margin: 0; font-size: 32px; line-height: 1.25; letter-spacing: -0.025em; color: #17234c; }
.form-heading p { margin: 12px 0 0; color: #657392; font-size: 14px; line-height: 1.6; }
.login-form :deep(.el-form-item) { margin-bottom: 22px; }
.login-form :deep(.el-form-item__label) { font-weight: 650; color: #273656; padding-bottom: 9px; }
.login-form :deep(.el-input__wrapper) { min-height: 48px; border-radius: 9px; box-shadow: 0 0 0 1px #dce4f0 inset; }
.login-form :deep(.el-input__wrapper:hover) { box-shadow: 0 0 0 1px #92b5f3 inset; }
.login-form :deep(.el-input__wrapper.is-focus) { box-shadow: 0 0 0 2px #2365e8 inset; }
.submit-button { width: 100%; height: 48px; margin-top: 6px; border-radius: 9px; font-weight: 700; background: #175de6; border-color: #175de6; }
.submit-button:hover,
.submit-button:focus { background: #0b4bca; border-color: #0b4bca; }
.demo-accounts { margin-top: 24px; padding: 14px 16px; border: 1px solid #e1e9f5; border-radius: 9px; background: #f7f9fd; }
.demo-accounts p { margin: 0 0 8px; font-size: 13px; font-weight: 700; color: #273656; }
.demo-accounts table { width: 100%; border-collapse: collapse; font-size: 12px; text-align: left; }
.demo-accounts th { padding: 5px 8px 6px 0; color: #7786a0; font-weight: 600; }
.demo-accounts td { padding: 5px 8px 5px 0; color: #465a7a; }
.demo-accounts tbody tr + tr { border-top: 1px solid #e6edf7; }
.help-text { margin: 22px 0 0; color: #7d8aa3; font-size: 13px; line-height: 1.5; }
.access-footer { margin: 32px 0 0; color: #a1abc0; font-size: 12px; text-align: center; }
@media (max-width: 900px) {
  .login-page { grid-template-columns: minmax(0, 1fr) minmax(380px, 0.9fr); }
  .story-art { background-position: 59% center; }
  .story-message h1 { font-size: 38px; }
}
@media (max-width: 700px) {
  .login-page { display: block; }
  .story { min-height: 250px; }
  .story-content { padding: 24px; }
  .story-message { margin-top: 30px; }
  .story-message h1 { font-size: 30px; }
  .story-message p { margin-top: 10px; font-size: 13px; max-width: 260px; }
  .story-art { background-position: 70% center; }
  .story-shade { background: linear-gradient(90deg, rgba(7, 35, 111, 0.74), rgba(8, 47, 151, 0.18)); }
  .story-steps { display: none; }
  .brand { font-size: 14px; }
  .brand img { width: 34px; height: 34px; }
  .access { min-height: calc(100vh - 250px); padding: 38px 24px 20px; }
  .form-heading { margin-bottom: 28px; }
  .form-heading h2 { font-size: 27px; }
}
@media (max-width: 420px) {
  .story-art { background-position: 66% center; }
  .story-message h1 { font-size: 27px; }
}
</style>
