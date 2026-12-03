<template>
  <div v-loading="loading">
    <div class="page-head"><div><h2>我的考试</h2><p>查看所属班级的考试安排，进入考试或回顾已提交的答卷。</p></div></div>
    <CandidateIdentity :name="user.user?.realName" :student-no="user.user?.studentNo" :phone="user.user?.phone" :class-name="user.user?.className" />
    <el-alert v-if="!user.user?.phone" title="你的档案尚未填写手机号，请联系管理员补全后参加考试。" type="warning" :closable="false" style="margin-bottom:16px" />
    <p class="exam-tip">作答期间答案自动保存；倒计时以服务器截止时间为准。断网时答案暂存在当前浏览器，务必在截止前恢复连接。</p>
    <div v-if="loadError" class="empty-panel">考试列表加载失败，请刷新页面重试。</div>
    <div v-else-if="!loading && !list.length" class="empty-panel">目前没有分配给你的考试。有新安排后，会显示在这里。</div>
    <div v-for="item in list" :key="item.examId" class="exam-card">
      <div>
        <h3>{{ item.examName }}</h3>
        <p class="exam-time">{{ item.startTime }} 至 {{ item.endTime }}</p>
        <div class="exam-meta"><span>时长 {{ item.durationMinutes }} 分钟</span><span>满分 {{ item.totalPaperScore }} 分</span></div>
        <p v-if="item.antiCheatEnabled" class="monitor-tip">切屏监控：默认全屏，第一次切屏警告，第二次切屏自动交卷。</p>
      </div>
      <div class="actions">
        <el-tag>{{ statusText(item) }}</el-tag>
        <el-button v-if="canStart(item)" type="primary" @click="go(item)">开始考试</el-button>
        <el-button v-else-if="item.recordStatus === 'ANSWERING'" type="primary" @click="go(item)">继续答题</el-button>
        <el-button v-else-if="item.recordId" @click="$router.push(`/student/review/${item.recordId}`)">查看答卷</el-button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ElAlert, ElButton, ElTag } from 'element-plus'
import CandidateIdentity from '../../components/CandidateIdentity.vue'
import { useUserStore } from '../../stores/user'
const user = useUserStore()
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { myExams } from '../../api'

const router = useRouter()
const list = ref([])
const loading = ref(true)
const loadError = ref(false)
function statusText(item) {
  if (item.recordStatus === 'MARKING') return '阅卷中'
  if (item.recordStatus === 'FINISHED') return item.totalScore == null ? '已完成，成绩未公布' : `已完成 ${item.totalScore} 分`
  if (item.recordStatus === 'ANSWERING') return '答题中'
  return { PUBLISHED: '未开始', ONGOING: '进行中', FINISHED: '已结束' }[item.runtimeStatus] || item.runtimeStatus
}
function canStart(item) {
  return item.runtimeStatus === 'ONGOING' && !item.recordStatus
}
async function go(item) {
  const rules = item.antiCheatEnabled
    ? '本场启用切屏监控：默认全屏，第一次切屏警告，第二次切屏自动交卷。切换标签页、离开考试窗口或离开试卷页面均会触发，不设宽限时间。'
    : '本场未启用切屏次数监控。'
  try {
    await ElMessageBox.confirm(`${rules} 答案每 20 秒自动保存，断网时保留本机副本，但截止后服务器不再接收新答案。考试达到截止时间或教师收卷后将自动提交。请保持网络连接。`, '考前须知', { confirmButtonText: '已知悉，进入考试', cancelButtonText: '暂不进入', type: 'info', closeOnClickModal: false })
    await router.push(`/exam/${item.examId}`)
  } catch { /* 考生取消进入 */ }
}
onMounted(async () => {
  try {
    list.value = (await myExams()).data || []
  } catch {
    loadError.value = true
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.exam-tip { margin: 0 0 20px; padding: 12px 16px; border-left: 3px solid #3272e9; border-radius: 0 8px 8px 0; background: #eaf2ff; color: #355780; font-size: 13px; }
.empty-panel { padding: 48px 24px; text-align: center; border: 1px dashed #cbd8ea; border-radius: 12px; background: #fff; color: #677b9b; }
.exam-card {
  background: #fff; border: 1px solid #e0e8f3; border-radius: 12px;
  padding: 22px 24px; margin-bottom: 12px; display: flex; justify-content: space-between; gap: 20px; align-items: center;
}
h3 { margin: 0 0 10px; font-size: 18px; color: #1b2e57; }
p { margin: 0; color: var(--muted); }
.exam-time { font-size: 13px; }
.monitor-tip { margin-top:10px; font-size:12px; color:#9a5a14; line-height:1.7; }
.exam-meta { display: flex; gap: 16px; flex-wrap: wrap; margin-top: 8px; color: #7d8da7; font-size: 12px; }
.actions { display: flex; align-items: center; gap: 10px; flex-shrink: 0; }
@media (max-width: 700px) {
  .exam-card { align-items: flex-start; flex-direction: column; padding: 18px; }
  .actions { flex-wrap: wrap; }
}
</style>
