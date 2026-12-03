/* Optional browser integration smoke with SIMULATED API responses.
 * Start `npm run preview -- --host 127.0.0.1 --port 4175` first.
 * Install Playwright, or point PLAYWRIGHT_MODULE at its package directory.
 */
const { chromium } = require(process.env.PLAYWRIGHT_MODULE || 'playwright')
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')

async function main() {
  const browser = await chromium.launch({ headless: true, ...(process.env.CHROME_EXECUTABLE ? { executablePath: process.env.CHROME_EXECUTABLE } : {}) })
  const context = await browser.newContext({ viewport: { width: 1440, height: 1000 } })
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  let role = 'STUDENT', registered = 0, switches = 0, saved = [], eventIds = [], status = 'ANSWERING', rejectSubmit = true
  const now = Date.now()
  const baseURL = process.env.SMOKE_BASE_URL || 'http://127.0.0.1:4175'
  const questions = [{ questionId: 1, seq: 1, content: '请说明 Kubernetes 命名空间的作用。', questionType: 'ESSAY', questionScore: 10, studentAnswer: '', flagged: 0, options: [] }]
  const take = () => ({ recordId: 1, examId: 1, examName: '线上考试浏览器验收', recordStatus: status, deadline: new Date(now + 3600000).toISOString(), serverTime: new Date().toISOString(), remainingSeconds: 3600, questions, antiCheatEnabled: 1, maxSwitchCount: 3, switchGraceSeconds: 0, switchCount: switches })
  const user = () => ({ id: 1, username: 'browser_test', realName: '浏览器考生', role, token: 'simulated-token' })
  const exams = () => [{ examId: 1, recordId: status === 'ANSWERING' ? null : 1, examName: '线上考试浏览器验收', runtimeStatus: 'ONGOING', recordStatus: status === 'ANSWERING' ? null : status, startTime: '2026-11-18 08:00:00', endTime: '2026-11-18 23:59:00', durationMinutes: 60, totalPaperScore: 10, antiCheatEnabled: 1, maxSwitchCount: 3, switchGraceSeconds: 0 }]
  await page.route('**/api/**', async route => {
    const req = route.request(), pathname = new URL(req.url()).pathname
    const respond = data => route.fulfill({ contentType: 'application/json', body: JSON.stringify({ code: 0, data }) })
    if (pathname.endsWith('/auth/avatar')) return route.fulfill({ status: 204 })
    if (pathname.endsWith('/auth/register')) { registered++; return respond(user()) }
    if (pathname.endsWith('/auth/me')) return respond(user())
    if (pathname.endsWith('/student/exams')) return respond(exams())
    if (pathname.endsWith('/start') || pathname.endsWith('/heartbeat')) return respond(take())
    if (pathname.endsWith('/answers')) { saved = req.postDataJSON(); return respond(null) }
    if (pathname.endsWith('/events') && req.method() === 'POST') {
      const event = req.postDataJSON()
      if (!eventIds.includes(event.eventId)) { eventIds.push(event.eventId); switches++ }
      return respond(take())
    }
    if (pathname.endsWith('/submit')) {
      if (rejectSubmit) return route.fulfill({ contentType: 'application/json', body: JSON.stringify({ code: 1, message: '模拟网络提交失败' }) })
      status = 'MARKING'; return respond(null)
    }
    if (pathname.endsWith('/monitor')) return respond([{ studentId: 1, studentNo: 'smoke001', name: '浏览器考生', recordId: 1, recordStatus: status, switchCount: switches, lastHeartbeatAt: new Date().toISOString(), deadline: take().deadline, submitType: 'MANUAL', totalScore: null }])
    if (pathname.endsWith('/events')) return respond(eventIds.map(id => ({ eventId: id, eventType: 'SCREEN_SWITCH', hiddenSeconds: 0, counted: 1, createdAt: new Date().toISOString() })))
    if (pathname === '/api/exams/1') return respond({ exam: { id: 1, examName: '线上考试浏览器验收' } })
    return respond({})
  })
  try {
    await page.goto(`${baseURL}/register`)
    await page.getByLabel('用户名', { exact: true }).fill('browser_test')
    await page.getByLabel('学号', { exact: true }).fill('smoke001')
    await page.getByLabel('姓名', { exact: true }).fill('浏览器考生')
    await page.getByLabel('班级', { exact: true }).fill('云计算 01 班')
    await page.getByLabel('密码', { exact: true }).fill('testPassword123')
    await page.getByLabel('确认密码', { exact: true }).fill('mismatch')
    await page.getByRole('button', { name: '注册并登录', exact: true }).click()
    await page.getByText('两次输入的密码需一致', { exact: true }).waitFor()
    assert.equal(registered, 0)
    await page.getByLabel('确认密码', { exact: true }).fill('testPassword123')
    await page.getByRole('button', { name: '注册并登录', exact: true }).click()
    await page.waitForURL('**/student')
    assert.equal(registered, 1)
    await page.getByRole('button', { name: '开始考试', exact: true }).click()
    await page.getByText('允许 3 次，超过后服务器立即收卷。', { exact: false }).waitFor()
    await page.getByRole('button', { name: '已知悉，进入考试', exact: true }).click()
    await page.waitForURL('**/exam/1')
    await page.locator('textarea').fill('命名空间用于划分集群中的资源，并配合配额与权限进行管理。')
    await page.waitForResponse(res => res.url().endsWith('/answers') && res.status() === 200)
    assert.match(saved[0].studentAnswer, /资源/)
    await page.getByRole('button', { name: '标记未确定', exact: true }).click()
    await page.waitForResponse(res => res.url().endsWith('/answers') && res.status() === 200)
    assert.equal(saved[0].flagged, 1)
    const away = () => page.evaluate(() => {
      window.dispatchEvent(new Event('blur'))
      Object.defineProperty(document, 'hidden', { configurable: true, get: () => true })
      document.dispatchEvent(new Event('visibilitychange'))
    })
    const back = () => page.evaluate(() => {
      Object.defineProperty(document, 'hidden', { configurable: true, get: () => false })
      document.dispatchEvent(new Event('visibilitychange'))
      window.dispatchEvent(new Event('focus'))
    })
    await Promise.all([page.waitForResponse(res => res.url().endsWith('/events')), away()])
    await page.waitForTimeout(400)
    assert.equal(switches, 1)
    await back()
    await page.waitForTimeout(3200) // let login toast clear before the visual capture
    await Promise.all([page.waitForResponse(res => res.url().endsWith('/events')), away()])
    assert.equal(switches, 2)
    assert.notEqual(eventIds[0], eventIds[1])
    await back()
    const outputDir = process.env.SMOKE_OUTPUT_DIR || path.join(process.cwd(), 'test-artifacts')
    await fs.mkdir(outputDir, { recursive: true })
    await page.screenshot({ path: path.join(outputDir, 'exam-taking-simulated.png'), fullPage: true })
    await page.getByRole('button', { name: '交卷', exact: true }).click()
    await page.getByRole('button', { name: '确定', exact: true }).click()
    await page.getByText(/交卷未成功：模拟网络提交失败/).waitFor()
    assert.match(page.url(), /\/exam\/1$/)
    rejectSubmit = false
    await page.getByRole('button', { name: '交卷', exact: true }).click()
    await page.getByRole('button', { name: '确定', exact: true }).click()
    await page.waitForURL('**/student/records')
    await page.goto(`${baseURL}/admin/users`)
    await page.waitForURL('**/student')
    role = 'ADMIN'
    await page.evaluate(data => localStorage.setItem('user', JSON.stringify(data)), user())
    await page.goto(`${baseURL}/admin/exams/1/monitor`)
    await page.getByRole('heading', { name: /实时监控/ }).waitFor()
    await page.getByText('待阅卷', { exact: true }).waitFor()
    await page.getByRole('button', { name: '行为日志', exact: true }).click()
    await page.getByText('已计入', { exact: true }).first().waitFor()
    await page.waitForTimeout(400) // wait for the drawer's CSS transition
    await page.screenshot({ path: path.join(outputDir, 'exam-monitor-simulated.png'), fullPage: true })
    assert.deepEqual(errors, [])
    console.log(JSON.stringify({ success: true, evidence: 'SIMULATED_API_BROWSER_SMOKE', registered, switches, preservedFlag: saved[0].flagged, assertions: ['registration-validation', 'student-role-route', 'answer-save', 'flag-save', 'screen-event-deduplication', 'failed-submit-stays-on-exam', 'retry-submit-navigates-on-success', 'monitor-and-event-log'], screenshots: outputDir }))
  } finally { await browser.close() }
}
main().catch(error => { console.error(error); process.exitCode = 1 })
