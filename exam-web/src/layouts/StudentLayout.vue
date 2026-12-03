<template>
  <div class="s-layout">
    <header class="s-top">
      <div class="logo">
        <img src="../assets/brand-mark.svg" alt="" />
        <span>教学考试平台</span>
      </div>
      <nav>
        <router-link to="/student">待考 / 考试</router-link>
        <router-link to="/student/records">我的成绩</router-link>
        <router-link to="/student/knowledge">知识点掌握</router-link>
      </nav>
      <div class="right">
        <UserAvatar size="sm" />
        <span>{{ user.displayName }}</span>
        <el-button text @click="onLogout">退出</el-button>
      </div>
    </header>
    <main class="s-body">
      <router-view />
    </main>
  </div>
</template>

<script setup>
import { ElButton } from 'element-plus'
import { onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { useUserStore } from '../stores/user'
import UserAvatar from '../components/UserAvatar.vue'

const router = useRouter()
const user = useUserStore()

onMounted(() => {
  if (user.token && !user.avatarLoaded) user.loadAvatar()
})

async function onLogout() {
  try { await user.signOut() } finally { router.push('/login') }
}
</script>

<style scoped>
.s-layout { min-height: 100%; }
.s-top {
  height: 60px; background: #fff; border-bottom: 1px solid var(--line);
  display: flex; align-items: center; padding: 0 28px; gap: 28px;
}
.logo { font-weight: 700; display: flex; align-items: center; gap: 8px; }
.logo img { width: 28px; height: 28px; object-fit: contain; border-radius: 6px; }
nav { display: flex; gap: 18px; }
nav a { color: var(--muted); text-decoration: none; font-size: 14px; }
nav a.router-link-exact-active { color: var(--accent); font-weight: 600; }
.right { margin-left: auto; display: flex; align-items: center; gap: 8px; }
.s-body { max-width: 1080px; margin: 0 auto; padding: 24px 20px 48px; }
@media (max-width: 760px) {
  .s-top { height: auto; min-height: 60px; flex-wrap: wrap; padding: 12px 16px 0; gap: 0; }
  .logo { min-height: 36px; }
  .right { min-height: 36px; }
  nav { order: 3; flex: 0 0 100%; gap: 22px; overflow-x: auto; white-space: nowrap; padding: 12px 0; margin-top: 8px; border-top: 1px solid var(--line); }
  nav a { flex-shrink: 0; }
  .s-body { padding: 20px 16px 40px; }
}
@media (max-width: 480px) {
  .right > span { display: none; }
  .logo { font-size: 14px; }
}
</style>
