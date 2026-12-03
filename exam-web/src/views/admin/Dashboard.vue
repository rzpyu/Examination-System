<template>
  <div class="dashboard" v-loading="loading">
    <section class="overview" aria-labelledby="overview-title">
      <img class="overview-art" src="../../assets/welcome-hero.webp" alt="" />
      <div class="overview-shade" aria-hidden="true"></div>
      <div class="overview-content">
        <p class="today">{{ today }}</p>
        <h1 id="overview-title">{{ hello }}，{{ teacherName }}</h1>
        <p class="overview-subtitle">从考试进度到班级学情，今天的教学情况一目了然。</p>
        <div class="overview-actions">
          <el-button v-if="data.pendingMarking" class="hero-primary" @click="$router.push('/admin/marking')">
            处理待阅卷（{{ data.pendingMarking }}）
          </el-button>
          <el-button class="hero-secondary" @click="$router.push('/admin/analysis')">查看学情分析</el-button>
        </div>
      </div>
    </section>

    <div v-if="loadError" class="load-error" role="alert">
      <span>工作台数据加载失败，请检查网络后重试。</span>
      <el-button link type="primary" @click="loadDashboard">重新加载</el-button>
    </div>

    <section class="metrics" aria-label="教学概况">
      <div class="metric">
        <span class="metric-label">学员总数</span>
        <strong>{{ data.studentCount ?? '—' }}</strong>
        <span class="metric-note">当前登记的学员</span>
      </div>
      <div class="metric">
        <span class="metric-label">班级数量</span>
        <strong>{{ data.classCount ?? '—' }}</strong>
        <span class="metric-note">已建立的班级</span>
      </div>
      <div class="metric">
        <span class="metric-label">已交卷</span>
        <strong>{{ data.submittedCount ?? '—' }}</strong>
        <span class="metric-note">累计提交答卷</span>
      </div>
      <div class="metric">
        <span class="metric-label">平均分</span>
        <strong>{{ data.avgScore ?? '—' }}</strong>
        <span class="metric-note">及格率 {{ data.passRate ?? '—' }}%</span>
      </div>
    </section>

    <div class="work-grid">
      <section class="card exam-panel" aria-labelledby="recent-exams-title">
        <div class="card-head">
          <div>
            <h2 id="recent-exams-title">最近考试</h2>
            <p>查看考试进度与答卷提交情况</p>
          </div>
          <el-button link type="primary" @click="$router.push('/admin/exams')">查看全部</el-button>
        </div>
        <div class="table-wrap">
          <el-table :data="data.recentExams || []" empty-text="暂无考试，发布后会显示在这里">
            <el-table-column label="考试名称" min-width="180" :formatter="(row) => row.exam?.examName || '未命名考试'" />
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <el-tag size="small" :type="statusType(row.runtimeStatus)" effect="light">
                  {{ statusText(row.runtimeStatus) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="考生" width="72" prop="studentCount" />
            <el-table-column label="已交卷" width="80" prop="submittedCount" />
            <el-table-column label="操作" width="72">
              <template #default="{ row }">
                <el-button link type="primary" @click="$router.push({ path: '/admin/analysis', query: { examId: row.exam?.id } })">
                  分析
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </section>

      <div class="side-stack">
        <section class="marking-panel" aria-labelledby="marking-title">
          <div class="marking-icon"><el-icon><EditPen /></el-icon></div>
          <div>
            <p class="marking-label">阅卷提醒</p>
            <h2 id="marking-title">{{ data.pendingMarking || 0 }} <span>份答卷待阅</span></h2>
            <p class="marking-description">
              {{ data.pendingMarking ? '完成阅卷后，学生才能查看完整成绩。' : '当前没有待阅答卷。' }}
            </p>
          </div>
          <el-button class="marking-action" @click="$router.push('/admin/marking')">进入阅卷中心</el-button>
        </section>

        <section class="card class-panel" aria-labelledby="class-title">
          <div class="card-head">
            <div>
              <h2 id="class-title">班级学员</h2>
              <p>按班级查看学员分布</p>
            </div>
          </div>
          <div class="table-wrap">
            <el-table :data="data.classStats || []" empty-text="暂无班级数据">
              <el-table-column prop="className" label="班级" min-width="120" />
              <el-table-column prop="studentCount" label="学员数" width="80" />
              <el-table-column label="操作" width="70">
                <template #default="{ row }">
                  <el-button link type="primary" @click="$router.push({ path: '/admin/students', query: { className: row.className } })">
                    查看
                  </el-button>
                </template>
              </el-table-column>
            </el-table>
          </div>
          <div class="live-summary">
            <span>进行中考试 <strong>{{ data.ongoingExamCount || 0 }}</strong> 场</span>
            <span>答题中 <strong>{{ data.answeringCount || 0 }}</strong> 人</span>
          </div>
        </section>
      </div>
    </div>

    <section class="card activity-panel" aria-labelledby="activity-title">
      <div class="card-head">
        <div>
          <h2 id="activity-title">最近动态</h2>
          <p>近期的管理与考试操作</p>
        </div>
      </div>
      <p v-if="!(data.recentLogs || []).length" class="activity-empty">暂无操作记录。创建考试或完成阅卷后，动态会显示在这里。</p>
      <ol v-else class="activity-list">
        <li v-for="item in data.recentLogs" :key="item.id">
          <span class="activity-dot" aria-hidden="true"></span>
          <div>
            <strong>{{ item.operation }}</strong>
            <span v-if="item.detail">{{ item.detail }}</span>
          </div>
          <time>{{ item.createdAt }}</time>
        </li>
      </ol>
    </section>
  </div>
</template>

<script setup>
import { EditPen } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElTable, ElTableColumn, ElTag } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { dashboard } from '../../api'
import { useUserStore } from '../../stores/user'

const store = useUserStore()
const data = reactive({})
const loading = ref(true)
const loadError = ref(false)
const map = { DRAFT: '草稿', PUBLISHED: '未开始', ONGOING: '进行中', FINISHED: '已结束' }
const statusText = (status) => map[status] || status || '未知'
const statusType = (status) => ({ ONGOING: 'success', PUBLISHED: 'warning', FINISHED: 'info' })[status] || 'info'
const teacherName = computed(() => store.displayName || '老师')
const hello = computed(() => {
  const hour = new Date().getHours()
  if (hour < 6) return '凌晨好'
  if (hour < 11) return '早上好'
  if (hour < 14) return '中午好'
  if (hour < 18) return '下午好'
  return '晚上好'
})
const today = new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric', weekday: 'long' }).format(new Date())

async function loadDashboard() {
  loading.value = true
  loadError.value = false
  try {
    const res = await dashboard()
    Object.assign(data, res.data)
  } catch {
    loadError.value = true
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  store.loadMe().catch(() => {})
  loadDashboard()
})
</script>

<style scoped>
.dashboard { display: grid; gap: 18px; }
.overview {
  position: relative;
  min-height: 255px;
  border-radius: 18px;
  background: #135be0;
  color: #fff;
  overflow: hidden;
}
.overview-art {
  position: absolute;
  top: 0;
  right: 0;
  width: 54%;
  height: 100%;
  object-fit: cover;
  object-position: 73% center;
}
.overview-shade {
  position: absolute;
  inset: 0;
  background: linear-gradient(90deg, #1747ad 0%, #1258dc 48%, rgba(18, 88, 220, 0.05) 100%);
}
.overview-content { position: relative; z-index: 1; padding: 32px 36px; max-width: 650px; }
.today { margin: 0 0 12px; color: #d4e4ff; font-size: 13px; font-weight: 600; }
.overview h1 { margin: 0; font-size: clamp(25px, 2.3vw, 34px); letter-spacing: -0.025em; line-height: 1.3; }
.overview-subtitle { margin: 10px 0 22px; color: #e5efff; font-size: 14px; line-height: 1.6; }
.overview-actions { display: flex; flex-wrap: wrap; gap: 10px; }
.overview-actions :deep(.el-button + .el-button) { margin-left: 0; }
.hero-primary,
.hero-secondary { height: 38px; border-radius: 7px; font-weight: 650; }
.hero-primary { background: #fff; border-color: #fff; color: #1747ad; }
.hero-primary:hover { background: #edf4ff; border-color: #edf4ff; color: #1747ad; }
.hero-secondary { background: rgba(255, 255, 255, 0.12); border-color: rgba(255, 255, 255, 0.58); color: #fff; }
.hero-secondary:hover { background: rgba(255, 255, 255, 0.24); border-color: #fff; color: #fff; }
.load-error { padding: 12px 16px; border: 1px solid #f6c8c8; border-radius: 9px; background: #fff3f3; color: #8f3333; display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.metrics {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  background: #fff;
  border: 1px solid #e2eaf5;
  border-radius: 14px;
  padding: 20px 6px;
}
.metric { padding: 4px 24px; display: flex; flex-direction: column; min-width: 0; }
.metric + .metric { border-left: 1px solid #e8edf5; }
.metric-label { font-size: 13px; color: #536582; font-weight: 600; }
.metric strong { margin: 6px 0 4px; font-size: 30px; line-height: 1.2; letter-spacing: -0.045em; color: #182d61; }
.metric-note { font-size: 12px; color: #8592a8; }
.work-grid { display: grid; grid-template-columns: minmax(0, 1.45fr) minmax(310px, 0.8fr); gap: 18px; align-items: start; }
.card { border-radius: 14px; border-color: #e2eaf5; padding: 22px; min-width: 0; }
.card-head { display: flex; align-items: start; justify-content: space-between; gap: 12px; margin-bottom: 18px; }
.card-head h2 { margin: 0; color: #1b2d53; font-size: 18px; line-height: 1.4; }
.card-head p { margin: 4px 0 0; color: #8896ac; font-size: 12px; }
.table-wrap { min-width: 0; overflow-x: auto; }
.table-wrap :deep(.el-table) { --el-table-header-bg-color: #f7f9fd; --el-table-border-color: #edf1f7; color: #334463; }
.table-wrap :deep(.el-table th.el-table__cell) { color: #71819b; font-weight: 650; }
.table-wrap :deep(.el-table::before) { display: none; }
.side-stack { display: grid; gap: 18px; }
.marking-panel {
  min-height: 186px;
  padding: 22px;
  border-radius: 14px;
  background: #fff3e9;
  border: 1px solid #ffe1c6;
  display: grid;
  grid-template-columns: 40px 1fr;
  gap: 12px;
}
.marking-icon { width: 40px; height: 40px; border-radius: 10px; display: grid; place-items: center; background: #ffe0c1; color: #a95312; font-size: 20px; }
.marking-label { margin: 1px 0 4px; color: #9b5b27; font-size: 12px; font-weight: 700; }
.marking-panel h2 { margin: 0; color: #713507; font-size: 30px; line-height: 1.2; }
.marking-panel h2 span { font-size: 16px; font-weight: 650; }
.marking-description { margin: 7px 0 0; color: #986d4d; font-size: 12px; line-height: 1.5; }
.marking-action { grid-column: 2; justify-self: start; margin-top: 3px; border-color: #b86b2d; color: #91460e; background: transparent; font-weight: 650; }
.marking-action:hover { border-color: #91460e; color: #713507; background: #ffead8; }
.live-summary { display: flex; flex-wrap: wrap; gap: 6px 18px; border-top: 1px solid #edf1f7; padding-top: 13px; margin-top: 10px; color: #77859a; font-size: 12px; }
.live-summary strong { color: #244b9d; }
.activity-panel { padding-bottom: 16px; }
.activity-empty { margin: 0 0 4px; color: #8391a9; font-size: 13px; }
.activity-list { list-style: none; padding: 0; margin: 0; }
.activity-list li { display: flex; align-items: start; gap: 12px; padding: 11px 0; border-top: 1px solid #edf1f7; color: #64738b; font-size: 13px; }
.activity-dot { width: 7px; height: 7px; border-radius: 50%; flex: 0 0 7px; background: #2670ed; margin-top: 6px; }
.activity-list li div { display: flex; gap: 8px; flex: 1; min-width: 0; flex-wrap: wrap; }
.activity-list strong { color: #2d3d5d; font-weight: 650; }
.activity-list time { color: #9aa6ba; white-space: nowrap; font-size: 12px; }
@media (max-width: 1160px) {
  .work-grid { grid-template-columns: 1fr; }
  .side-stack { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 760px) {
  .overview { min-height: 255px; }
  .overview-art { width: 65%; opacity: 0.62; object-position: 72% center; }
  .overview-shade { background: linear-gradient(90deg, #1747ad 0%, rgba(18, 88, 220, 0.87) 70%, rgba(18, 88, 220, 0.2)); }
  .overview-content { padding: 26px; }
  .metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); padding: 8px; }
  .metric { padding: 14px; }
  .metric:nth-child(3) { border-left: 0; }
  .metric:nth-child(n + 3) { border-top: 1px solid #e8edf5; }
  .side-stack { grid-template-columns: 1fr; }
  .activity-list li { flex-wrap: wrap; }
  .activity-list time { margin-left: 19px; }
}
@media (max-width: 480px) {
  .overview-art { width: 100%; opacity: 0.25; }
  .overview-shade { background: rgba(17, 74, 180, 0.72); }
  .overview h1 { font-size: 26px; }
  .overview-actions { gap: 8px; }
  .overview-actions :deep(.el-button) { margin: 0; }
  .metric strong { font-size: 25px; }
  .card { padding: 16px; }
}
</style>
