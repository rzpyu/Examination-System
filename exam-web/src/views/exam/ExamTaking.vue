<template>
  <div v-if="!entered" class="load-state fullscreen-entry">
    <h2>全屏考试</h2><p>考试默认全屏。第一次切屏警告，第二次切屏自动交卷。</p>
    <p v-if="loadError" class="danger">{{ loadError }}</p>
    <el-button type="primary" :loading="entering" @click="enterFullscreen">进入全屏并开始考试</el-button>
    <el-button @click="$router.push('/student')">返回考试列表</el-button>
  </div>
  <template v-else>
  <div class="take" v-if="paper">
    <header>
      <strong>{{ paper.examName }}</strong>
      <span :class="{ danger: remain < 300 }">剩余 {{ clock }}</span>
      <el-button type="primary" :loading="submitting" :disabled="finished || switchDetected" @click="submit(true)">交卷</el-button>
    </header>
    <CandidateIdentity style="margin:12px 20px" :name="paper.studentName" :student-no="paper.studentNo" :phone="paper.phone" :class-name="paper.className" />
    <div class="session-bar" role="status" aria-live="polite">
      <span :class="{ danger: !online }">{{ online ? saveStatus : '网络已断开，答案暂存在本机，联网后自动重试' }}</span>
      <span v-if="paper.antiCheatEnabled" data-testid="switch-count">已检测切屏 {{ visibleSwitchCount }} 次 · 第一次警告，第二次交卷<span v-if="pendingSwitchCount"> · {{ pendingSwitchCount }} 次待确认</span><span v-if="pendingCount"> · {{ pendingCount }} 条记录待同步</span></span>
      <el-button size="small" :disabled="submitting || finished" @click="retrySync">重试同步</el-button>
    </div>
    <el-alert v-if="submitError" :title="submitError" type="error" :closable="false" show-icon />
    <el-alert v-else-if="monitorError" :title="monitorError" type="warning" :closable="false" show-icon />
    <el-alert v-if="screenNotice" class="screen-notice" data-testid="screen-notice" :title="screenNotice" :type="noticeType" :closable="false" show-icon />
    <div v-if="paper.antiCheatEnabled" class="rules">默认全屏考试。第一次切屏警告，第二次立即自动交卷。退出全屏、切换标签页或离开窗口计为切屏；同一次离开合并计数。</div>
    <div v-if="!fullscreenActive && !finished" class="fullscreen-gate" role="alert">
      <h2>{{ switchDetected ? '第二次切屏，正在交卷' : '请返回全屏考试' }}</h2>
      <p>{{ paper.antiCheatEnabled ? `已检测切屏 ${visibleSwitchCount} 次，第一次警告，第二次交卷。` : '返回全屏后可继续作答，倒计时继续。' }}</p>
      <el-button v-if="!switchDetected" type="primary" @click="enterFullscreen">返回全屏继续考试</el-button>
    </div>
    <div class="wrap">
      <aside>
        <button
          v-for="q in paper.questions" :key="q.questionId"
          :class="{ on: q.questionId === current?.questionId, done: !!q.studentAnswer, flag: q.flagged === 1 }"
          :disabled="answerLocked" :aria-label="`第${q.seq}题`" :aria-current="q.questionId===current?.questionId?'step':undefined"
          @click="navigation.go(q.questionId)"
        >{{ q.seq }}</button>
      </aside>
      <section v-if="current" ref="questionPanel">
        <fieldset :disabled="answerLocked">
        <div class="question-heading"><div ref="questionMeta" tabindex="-1" class="meta" aria-live="polite">第 {{ current.seq }} 题 / {{ paper.questions.length }} · {{ typeLabel(current.questionType) }} · {{ current.questionScore }} 分</div><nav aria-label="题目翻页"><el-button :disabled="answerLocked || currentIndex<=0" @click="navigation.move(-1)">上一题</el-button><el-button type="primary" :disabled="answerLocked || currentIndex>=paper.questions.length-1" @click="navigation.move(1)">下一题</el-button></nav></div>
        <p class="navigation-help">单选、判断选定答案后自动进入下一题；多选及文字题填写完成后点击“完成本题，下一题”。可用上一题或题号返回修改，翻题不会交卷。</p>
        <div class="stem">{{ current.content }}</div>
        <QuestionImages :ids="current.contentImageIds" :context="{student:true,recordId:paper.recordId}" />
        <div v-if="current.questionType === 'SINGLE' || current.questionType === 'JUDGE'">
          <el-radio-group class="answer-options" v-model="current.studentAnswer" @change="onChoice">
            <div v-for="o in current.options" :key="o.optionKey"><el-radio :label="o.optionKey" style="display:block;margin:10px 0">
              {{ o.optionKey }}. {{ o.optionContent }}
            </el-radio><QuestionImages :ids="o.imageIds" :context="{student:true,recordId:paper.recordId}" /></div>
          </el-radio-group>
        </div>
        <div v-else-if="current.questionType === 'MULTIPLE'">
          <el-checkbox-group class="answer-options" :model-value="multi" @change="onMulti">
            <div v-for="o in current.options" :key="o.optionKey"><el-checkbox :label="o.optionKey" style="display:block;margin:10px 0">
              {{ o.optionKey }}. {{ o.optionContent }}
            </el-checkbox><QuestionImages :ids="o.imageIds" :context="{student:true,recordId:paper.recordId}" /></div>
          </el-checkbox-group>
        </div>
        <div v-else>
          <div v-if="current.questionType==='COMMAND'" class="hint">请填写命令文本；区分大小写，不在浏览器中执行命令。</div>
          <el-input :class="{'command-input':current.questionType==='COMMAND'}" v-model="current.studentAnswer" type="textarea" :rows="['ESSAY','TERM'].includes(current.questionType) ? 10 : 3" @input="changed" />
          <p v-if="current.questionType==='FILL'">填空题由教师人工阅卷，答案顺序是否影响得分由教师结合题意判断。</p><div v-if="isSubjective(current.questionType)" class="count">{{ (current.studentAnswer || '').length }} 字</div>
        </div>
        <el-button style="margin-top:16px" @click="toggleFlag">{{ current.flagged === 1 ? '取消标记' : '标记未确定' }}</el-button>
        <div class="question-actions"><el-button :disabled="answerLocked || currentIndex<=0" @click="navigation.move(-1)">上一题</el-button><el-button type="primary" :disabled="answerLocked" @click="completeQuestion">{{ currentIndex===paper.questions.length-1?'完成本题':'完成本题，下一题' }}</el-button></div>
        </fieldset>
      </section>
    </div>
  </div>
  <div v-else class="load-state"><p>{{ loadError || '正在连接考试服务器…' }}</p><el-button v-if="loadError" type="primary" @click="load">重试进入</el-button><el-button @click="$router.push('/student')">返回考试列表</el-button></div>
  </template>
</template>

<script setup>
import { ElAlert, ElButton, ElCheckbox, ElCheckboxGroup, ElInput, ElRadio, ElRadioGroup } from 'element-plus'
import CandidateIdentity from '../../components/CandidateIdentity.vue'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { startExam, saveAnswers, submitExam, reportExamEvent, examHeartbeat } from '../../api'
import QuestionImages from '../../components/QuestionImages.vue'
import { typeLabel, isSubjective } from '../../utils/questionTypes'
import { createAwayTracker, createEventQueue, syncServerClock, remainingSeconds, createSubmissionGate, projectedSwitchCount } from '../../utils/examSession'
import { createQuestionNavigation } from '../../utils/questionNavigation'

const route = useRoute()
const router = useRouter()
const paper = ref(null)
const current = ref(null)
const remain = ref(0)
const online = ref(navigator.onLine)
const saveStatus = ref('答案已与服务器同步')
const monitorError = ref('')
const submitError = ref('')
const loadError = ref('')
const submitting = ref(false)
const finished = ref(false)
const entered=ref(false), entering=ref(false), fullscreenActive=ref(!!document.fullscreenElement)
const switchDetected = computed(() => !!paper.value?.antiCheatEnabled && visibleSwitchCount.value >= 2)
const answerLocked=computed(()=>!paper.value || submitting.value || remain.value<=0 || finished.value || switchDetected.value || !fullscreenActive.value)
const currentIndex=computed(()=>paper.value?.questions.findIndex(q=>q.questionId===current.value?.questionId)??-1)
const questionPanel=ref(null),questionMeta=ref(null)
const navigation=createQuestionNavigation({questions:()=>paper.value?.questions||[],current:()=>current.value,locked:()=>answerLocked.value,
  select:q=>{current.value=q;nextTick(()=>{if(!disposed&&current.value?.questionId===q.questionId){questionPanel.value?.scrollTo({top:0});questionMeta.value?.focus({preventScroll:true})}})},
  onEmpty:()=>ElMessage.warning('请先填写本题答案；需要暂时跳过时可点击“下一题”或题号'),
  onLast:()=>ElMessage.info('已到最后一题，答案已保留。请检查后点击页面顶部“交卷”。')})
watch(answerLocked,value=>{if(value)navigation.cancel()})
const pendingCount = ref(0)
const submission = createSubmissionGate()
const localDueIds = ref([])
const confirmedIds = ref([])
const awayActive = ref(false)
const awaySeconds = ref(0)
const returnInfo = ref(null)
const visibleSwitchCount = computed(() => projectedSwitchCount(paper.value?.switchCount, confirmedIds.value, localDueIds.value))
const pendingSwitchCount = computed(() => Math.max(0, visibleSwitchCount.value - (paper.value?.switchCount || 0)))
const noticeType = computed(() => switchDetected.value ? 'error' : 'warning')
const screenNotice = computed(() => {
  if (!paper.value?.antiCheatEnabled || visibleSwitchCount.value < 1) return ''
  const duration = awayActive.value ? awaySeconds.value : returnInfo.value?.seconds
  const detail=duration != null ? `本次离开 ${duration.toFixed(1)} 秒。` : ''
  if (finished.value) return '第二次切屏，服务器已自动交卷，不能继续作答。'
  if (switchDetected.value) return `第二次切屏，答题已锁定，正在交卷${online.value ? '并等待服务器确认' : '，请恢复网络以完成交卷'}。${detail}`
  return `切屏警告（1/2）：再次切屏将自动交卷。请保持全屏并在考试窗口作答。${detail}`
})
async function enterFullscreen() {
  if(entering.value) return
  entering.value=true
  try {
    if(!document.fullscreenElement) {
      if(!document.documentElement.requestFullscreen) throw new Error('当前浏览器不支持全屏，请使用电脑版 Chrome 或 Edge')
      await document.documentElement.requestFullscreen()
    }
    fullscreenActive.value=!!document.fullscreenElement
    if(!entered.value) { entered.value=true; await load() }
    else onFullscreenChange()
  } catch(e) { loadError.value=e.message || '未能进入全屏，请允许全屏权限后重试'; ElMessage.warning(loadError.value) }
  finally { entering.value=false }
}
function onFullscreenChange() {
  fullscreenActive.value=!!document.fullscreenElement
  updateAway({fullscreenLost:!fullscreenActive.value,hidden:document.hidden,blurred:!document.hasFocus()})
}

let timer
let saver
let screenMessage
let awayTimer
let heartbeater
let debounce
let clockState
let tracker
let queue = createEventQueue()
let pendingAnswers = null
let saveFlight
let eventFlight
let heartbeatFlight
let lastSubmitAttempt = -Infinity
let disposed = false
let loading = false
let storageError = false
const storageKey = () => `exam-session:${paper.value.recordId}`

const clock = computed(() => {
  const s = Math.max(0, remain.value)
  const h = String(Math.floor(s / 3600)).padStart(2, '0')
  const m = String(Math.floor((s % 3600) / 60)).padStart(2, '0')
  const sec = String(s % 60).padStart(2, '0')
  return `${h}:${m}:${sec}`
})
const multi = computed(() => (current.value?.studentAnswer || '').split(',').filter(Boolean))

function payload() {
  return paper.value.questions.map(q => ({
    questionId: q.questionId,
    studentAnswer: q.studentAnswer,
    flagged: q.flagged || 0
  }))
}
function cache() {
  pendingCount.value = queue.snapshot().length
  if (!paper.value || finished.value) return
  try {
    localStorage.setItem(storageKey(), JSON.stringify({ answers: pendingAnswers, events: queue.snapshot(), episode: tracker?.snapshot(), localDueIds: localDueIds.value, switchDetected: switchDetected.value }))
  } catch {
    storageError = true
    monitorError.value = '浏览器本机存储不可用，离线恢复可能失败。请保持当前页面并确认答案已同步。'
  }
}
function changed() {
  if (finished.value) return
  pendingAnswers = payload()
  saveStatus.value = '答案待同步'
  cache()
  clearTimeout(debounce)
  debounce = setTimeout(() => persist().catch(() => {}), 800)
}
function onChoice(){changed();navigation.answered()}
function completeQuestion(){if(answerLocked.value)return;changed();navigation.complete()}
async function persist() {
  if (!paper.value || finished.value) return
  if (saveFlight) { await saveFlight; if (pendingAnswers) return persist(); return }
  if (!pendingAnswers) return
  const snapshot = payload()
  const signature = JSON.stringify(snapshot)
  saveStatus.value = '正在保存答案…'
  saveFlight = (async () => {
    try {
      await saveAnswers(paper.value.recordId, snapshot)
      if (signature === JSON.stringify(payload())) pendingAnswers = null
      saveStatus.value = pendingAnswers ? '新答案待同步' : `答案已保存 ${new Date().toLocaleTimeString('zh-CN', { hour12: false })}`
      cache()
    } catch (err) { saveStatus.value = '答案保存失败，已保留在本机并将自动重试'; throw err }
  })()
  try { await saveFlight } finally { saveFlight = null }
}
function onMulti(val) {
  current.value.studentAnswer = val.join(',')
  changed()
}
function toggleFlag() {
  current.value.flagged = current.value.flagged === 1 ? 0 : 1
  changed()
}
async function confirmed(type) {
  if (finished.value || disposed) return
  finished.value = true
  ElMessageBox.close()
  screenMessage?.close()
  clearInterval(timer); clearInterval(saver); clearInterval(heartbeater); clearTimeout(debounce); clearTimeout(awayTimer)
  try { localStorage.removeItem(storageKey()) } catch { /* 已由服务器收卷 */ }
  const reason = { AUTO: '时间到，服务器已确认收卷', TIMEOUT: '时间到，服务器已确认收卷', CHEAT_LIMIT: '切屏超限，服务器已确认收卷', SCREEN_SWITCH: '切屏超限，服务器已确认收卷', SWITCH_LIMIT: '切屏超限，服务器已确认收卷', FORCE: '教师已收卷', FORCED: '教师已收卷', ADMIN: '教师已收卷', UNPUBLISHED: '考试已下架，服务器已收卷', STOPPED: '考试已结束，服务器已收卷', EXAM_STOPPED: '考试已结束，服务器已收卷' }
  if (type === 'CHEAT_LIMIT') {
    await ElMessageBox.alert('已检测到第二次切屏，服务器已自动交卷，不能继续作答。', '第二次切屏 已自动交卷', {
      type: 'error', confirmButtonText: '查看成绩', closeOnClickModal: false, closeOnPressEscape: false, showClose: false
    }).catch(() => {})
  } else ElMessage.success(reason[type] || '服务器已确认交卷')
  if(document.fullscreenElement) await document.exitFullscreen().catch(()=>{})
  if (!disposed) await router.replace('/student/records')
}
async function applyServer(data) {
  if (disposed || !data) return
  clockState = syncServerClock(data, performance.now())
  remain.value = remainingSeconds(clockState.deadline, performance.now(), clockState.offset)
  const { questions, countedEventIds, ...metadata } = data
  confirmedIds.value = [...new Set([...confirmedIds.value, ...(countedEventIds || [])])]
  localDueIds.value = localDueIds.value.filter(id => !confirmedIds.value.includes(id))
  metadata.switchCount = Math.max(paper.value.switchCount || 0, metadata.switchCount || 0)
  Object.assign(paper.value, metadata)
  if (data.recordStatus && data.recordStatus !== 'ANSWERING') await confirmed(data.submitType)
}
function showScreenMessage(message, type = 'warning') {
  screenMessage?.close()
  screenMessage = ElMessage({ type, message, duration: 5000, showClose: true, offset: 72, customClass: 'exam-screen-toast' })
}
function acceptEvent(event) {
  if (!event || finished.value || disposed) return
  if ((event.eventType === 'SCREEN_LEAVE' || event.eventType === 'SCREEN_SWITCH') && !localDueIds.value.includes(event.eventId) && !confirmedIds.value.includes(event.eventId)) {
    localDueIds.value = [...localDueIds.value, event.eventId]
    showScreenMessage(screenNotice.value, switchDetected.value ? 'error' : 'warning')
  }
  // Capture latest answers atomically with the initial event; never wait for slow autosave.
  queue.push({ ...event, ...(pendingAnswers ? { answers: payload() } : {}) })
  cache()
  flushEvents().catch(() => {})
}
function updateAway(signals) {
  if (!tracker || finished.value || disposed) return
  const now = Date.now(), before = tracker.snapshot()
  const due = tracker.update(signals, now), after = tracker.snapshot()
  if (!before && after) {
    returnInfo.value = null
    acceptEvent({ eventId: after.eventId, eventType: 'SCREEN_LEAVE', hiddenSeconds: 0 })

  }
  if (due && !after) acceptEvent(due)
  awayActive.value = !!after
  awaySeconds.value = after ? Math.max(0, (now - after.startedAt) / 1000) : 0
  clearTimeout(awayTimer)
  if (after && !after.queued) awayTimer = setTimeout(() => {
    const event = tracker?.dueEvent(Date.now())
    if (event) acceptEvent(event)
  }, Math.max(0, 0 - (now - after.startedAt)) + 5)
  if (before && !after) {
    const seconds = Math.max(0, (now - before.startedAt) / 1000)
    returnInfo.value = { eventId: before.eventId, seconds, confirmed: false, counted: false }
    acceptEvent({ eventId: before.eventId, eventType: 'SCREEN_RETURN', hiddenSeconds: Math.min(86400, Math.floor(seconds)) })
    showScreenMessage(screenNotice.value)
  }
  cache()
}
async function flushEvents() {
  if (eventFlight) return eventFlight
  if (!paper.value || finished.value) return
  eventFlight = (async () => {
    try {
      while (queue.peek() && !finished.value) {
        const event = queue.peek()
        const res = await reportExamEvent(paper.value.recordId, event)
        queue.acknowledge(event.eventId, event.eventType)
        cache()
        await applyServer(res.data)
        if (event.eventType === 'SCREEN_RETURN' && returnInfo.value?.eventId === event.eventId) {
          returnInfo.value = { ...returnInfo.value, confirmed: true, counted: confirmedIds.value.includes(event.eventId) }
          if (!finished.value) showScreenMessage(screenNotice.value, returnInfo.value.counted ? 'warning' : 'info')
        }
      }
      if (!storageError) monitorError.value = ''
    } catch (err) { monitorError.value = '切屏记录尚未得到服务器确认，已保留并将自动重试。第二次切屏会锁定答题。'; throw err }
  })()
  try { await eventFlight } finally { eventFlight = null }
}
async function heartbeat() {
  if (heartbeatFlight) return heartbeatFlight
  if (!paper.value || finished.value) return
  heartbeatFlight = (async () => {
    try {
      const res = await examHeartbeat(paper.value.recordId)
      await applyServer(res.data)
      if (!storageError && !queue.peek()) monitorError.value = ''
    } catch (err) { monitorError.value = '暂时无法连接考试服务器，正在重试。倒计时继续，答案仍保留在本机。'; throw err }
  })()
  try { await heartbeatFlight } finally { heartbeatFlight = null }
}
async function retrySync() {
  // Event requests carry their own answer snapshot and are independent of autosave latency.
  await Promise.allSettled([persist(), flushEvents(), heartbeat()])
}
async function submit(manual = false) {
  if (!paper.value || finished.value || submission.busy || disposed) return
  navigation.cancel()
  if (manual) {
    const unanswered=paper.value.questions.filter(q=>!(q.studentAnswer || '').trim()).map(q=>q.seq)
    try { await ElMessageBox.confirm(`${unanswered.length ? `还有 ${unanswered.length} 题未作答（题号：${unanswered.slice(0,20).join('、')}${unanswered.length>20?'…':''}）。` : '所有题目均已填写答案。'}确认交卷？交卷后不能修改，系统将先同步答案再提交。`, '提交答卷', {type:unanswered.length?'warning':'info',confirmButtonText:unanswered.length?'仍然交卷':'确认交卷',cancelButtonText:'继续作答'}) } catch { return }
    if (finished.value || submission.busy) return
  }
  submitting.value = true
  lastSubmitAttempt = performance.now()
  try {
    await submission.run(async () => {
      try { await persist() }
      catch (err) {
        // A deadline or teacher may have closed the record while saving.
        await heartbeat().catch(() => {})
        if (!finished.value) throw err
      }
      await flushEvents()
      if (finished.value) return
      await submitExam(paper.value.recordId, payload())
      await confirmed(manual ? 'MANUAL' : 'TIMEOUT')
    })
  } catch (err) {
    submitError.value = `${manual ? '交卷未成功' : '时间已到，自动交卷尚未确认'}：${err.response?.data?.message || err.message || '连接失败'}。${manual ? '答案已保留，请按提示处理后再次交卷。' : '请保持页面，恢复网络后将自动重试。'}`
  } finally { submitting.value = false }
}
function onVisibility() { if(document.hidden)navigation.cancel();updateAway({ hidden: document.hidden, blurred: document.hidden || !document.hasFocus() }); if (!document.hidden) retrySync() }
function onBlur() { navigation.cancel();updateAway({ blurred: true }) }
function onFocus() { updateAway({ blurred: false, hidden: document.hidden }); retrySync() }
function onPageHide() { updateAway({ hidden: true }) }
function onOnline() { online.value = true; retrySync() }
function onOffline() { online.value = false; cache() }
function tick() {
  if (finished.value || disposed) return
  const episode = tracker?.snapshot()
  if (episode) awaySeconds.value = Math.max(0, (Date.now() - episode.startedAt) / 1000)
  const event = tracker?.dueEvent(Date.now())
  if (event) acceptEvent(event)
  if (!clockState) return
  remain.value = remainingSeconds(clockState.deadline, performance.now(), clockState.offset)
  if (remain.value <= 0 && performance.now() - lastSubmitAttempt >= 5000) submit()
}
async function load() {
  if (loading || disposed) return
  loading = true
  loadError.value = ''
  try {
    const res = await startExam(route.params.examId)
    if (disposed) return
    paper.value = res.data
    current.value = paper.value.questions?.[0] || null
    let restored = {}
    try { restored = JSON.parse(localStorage.getItem(storageKey()) || '{}') || {} } catch { /* 忽略损坏缓存 */ }
    if (Array.isArray(restored.answers)) {
      for (const answer of restored.answers) {
        const question = paper.value.questions.find(q => q.questionId === answer.questionId)
        if (question) { question.studentAnswer = answer.studentAnswer; question.flagged = answer.flagged }
      }
      pendingAnswers = payload()
      saveStatus.value = '已恢复本机待同步答案'
    }
    localDueIds.value = Array.isArray(restored.localDueIds) ? restored.localDueIds : []
    queue = createEventQueue(Array.isArray(restored.events) ? restored.events : [])
    if (paper.value.antiCheatEnabled) {
      tracker = createAwayTracker({ graceSeconds: 0, restored: restored.episode,
        newId: () => globalThis.crypto?.randomUUID?.() || `${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}-${Math.random().toString(36).slice(2)}` })
    }
    await applyServer(res.data)
    if (finished.value) return
    cache()
    if (tracker) updateAway({ hidden: document.hidden, blurred: !document.hasFocus(), fullscreenLost: !document.fullscreenElement })
    document.addEventListener('visibilitychange', onVisibility)
    window.addEventListener('blur', onBlur)
    window.addEventListener('pagehide', onPageHide)
    window.addEventListener('focus', onFocus)
    window.addEventListener('online', onOnline)
    window.addEventListener('offline', onOffline)
    timer = setInterval(tick, 250)
    saver = setInterval(() => persist().catch(() => {}), 20000)
    heartbeater = setInterval(retrySync, 1000)
    await retrySync()
  } catch (err) { paper.value = null; loadError.value = err.message || '进入考试失败，请稍后重试。' }
  finally { loading = false }
}
onMounted(() => { document.addEventListener('fullscreenchange',onFullscreenChange); if(document.fullscreenElement) { entered.value=true; load() } })
onBeforeUnmount(() => {
  navigation.cancel()
  document.removeEventListener('fullscreenchange',onFullscreenChange)
  if (paper.value && !finished.value) updateAway({ hidden: true })
  cache()
  disposed = true
  screenMessage?.close()
  clearInterval(timer); clearInterval(saver); clearInterval(heartbeater); clearTimeout(debounce); clearTimeout(awayTimer)
  document.removeEventListener('visibilitychange', onVisibility)
  window.removeEventListener('blur', onBlur)
  window.removeEventListener('pagehide', onPageHide)
  window.removeEventListener('focus', onFocus)
  window.removeEventListener('online', onOnline)
  window.removeEventListener('offline', onOffline)
})
</script>

<style scoped>
.answer-options { display:flex; flex-direction:column; align-items:stretch; width:100%; }
.command-input :deep(textarea) { font-family:Consolas,monospace; }
.fullscreen-gate { position:fixed; inset:0; z-index:1800; display:flex; flex-direction:column; align-items:center; justify-content:center; background:rgba(248,250,252,.98); padding:24px; text-align:center; }
.fullscreen-entry { max-width:640px; margin:60px auto; }
.take { height: 100%; display: flex; flex-direction: column; background: #eef2f6; }
header {
  height: 56px; background: #0f172a; color: #fff;
  display: flex; align-items: center; justify-content: space-between; padding: 0 20px;
}
.danger { color: #fca5a5; font-variant-numeric: tabular-nums; font-size: 20px; font-weight: 700; }
header span { font-variant-numeric: tabular-nums; font-size: 20px; font-weight: 700; }
.wrap { flex: 1; display: grid; grid-template-columns: 220px 1fr; min-height: 0; }
aside {
  background: #fff; border-right: 1px solid var(--line); padding: 16px;
  display: grid; grid-template-columns: repeat(5, 1fr); gap: 8px; align-content: start;
}
aside button {
  height: 36px; border: 1px solid var(--line); background: #fff; border-radius: 8px; cursor: pointer;
}
aside button.done { background: #dbeafe; }
aside button.flag { outline: 2px solid #f59e0b; }
aside button.on { background: #1d4ed8; color: #fff; border-color: #1d4ed8; }
section { margin: 16px; background: #fff; border-radius: 12px; padding: 24px 28px; overflow: auto; }
.stem { font-size: 18px; line-height: 1.8; margin: 12px 0 20px; }
.meta { color: var(--muted); }
.question-heading{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:12px}.question-heading nav,.question-actions{display:flex;gap:10px;flex-wrap:wrap}.question-actions{justify-content:flex-end;margin-top:24px;padding-top:16px;border-top:1px solid var(--line)}.navigation-help{color:var(--muted);font-size:12px;line-height:1.7;margin:12px 0}.meta:focus-visible{outline:2px solid #2563eb;outline-offset:4px}aside button:disabled{cursor:default;opacity:.65}
.count { text-align: right; color: var(--muted); margin-top: 6px; }
fieldset { border:0; padding:0; margin:0; min-width:0; }
.session-bar { display:flex; flex-wrap:wrap; align-items:center; justify-content:space-between; gap:12px; padding:10px 20px; background:#fff; color:#475569; font-size:13px; }
.session-bar .danger { color:#b91c1c; font-size:13px; }
:global(.exam-screen-toast) { max-width:calc(100vw - 32px); }
:global(.exam-screen-toast .el-message__content) { line-height:1.6; }
.screen-notice { flex-shrink:0; border-radius:0; }
.rules { padding:8px 20px; background:#eff6ff; color:#34547b; font-size:12px; line-height:1.6; }
.load-state { padding:60px 24px; text-align:center; }
@media(max-width:700px) { header { padding:0 12px; gap:12px; } header strong { font-size:14px; } header span { font-size:16px; } .wrap { grid-template-columns:1fr; overflow:auto; } aside { grid-template-columns:repeat(8,1fr); border-right:0; } section { margin:12px; padding:18px; overflow:visible; } .session-bar,:global(.exam-screen-toast) { max-width:calc(100vw - 32px); }
:global(.exam-screen-toast .el-message__content) { line-height:1.6; }
.screen-notice { flex-shrink:0; border-radius:0; }
.rules { padding:10px 12px; } }
</style>
