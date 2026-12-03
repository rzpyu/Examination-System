<template>
  <div>
    <div class="page-head"><div><h2>{{ form.id ? '编辑考试' : '新建考试' }}</h2></div><el-button @click="$router.back()">返回</el-button></div>
    <div class="card">
      <el-form label-width="110px" style="max-width:720px">
        <el-form-item label="考试名称"><el-input v-model.trim="form.examName" maxlength="100" /></el-form-item>
        <el-form-item label="试卷">
          <el-select v-model="form.paperId" style="width:100%">
            <el-option v-for="p in papers" :key="p.id" :label="`${p.paperName}（${p.totalScore}分）`" :value="p.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="开始时间"><el-date-picker v-model="form.startTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" /></el-form-item>
        <el-form-item label="结束时间"><el-date-picker v-model="form.endTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" /></el-form-item>
        <el-form-item label="答题时长"><el-input-number v-model="form.durationMinutes" :min="1" /> 分钟</el-form-item>
        <el-form-item label="最早交卷"><el-input-number v-model="form.allowSubmitMinutes" :min="0" /> 分钟后</el-form-item>
        <el-form-item label="公布成绩"><el-switch v-model="form.resultVisible" :active-value="1" :inactive-value="0" /></el-form-item>
        <el-form-item label="公布答案"><el-switch v-model="form.answerVisible" :active-value="1" :inactive-value="0" /></el-form-item>
        <el-form-item label="切屏监控"><el-switch v-model="form.antiCheatEnabled" :active-value="1" :inactive-value="0" /></el-form-item>
        <el-form-item v-if="form.antiCheatEnabled" label="切屏规则"><el-alert title="默认全屏，第一次切屏警告，第二次切屏自动交卷。" type="warning" :closable="false" show-icon /></el-form-item>
        <el-form-item label="指定班级" required>
          <el-select v-model="form.classIds" multiple filterable style="width:100%" placeholder="选择可参加考试的班级">
            <el-option v-for="c in classes" :key="c.id" :label="`${c.className}（${c.studentCount}人）`" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item><span style="color:#64748b">所选班级内全部启用的学生账户均可参加。考试发布后新加入该班的学生也能参加；已开考答卷保留。</span></el-form-item>
        <el-form-item v-if="legacyAssignment"><el-alert title="这是旧版按个人分配的考试。保存前请选择班级，保存后将改为面向该班全部学生。" type="warning" :closable="false" /></el-form-item>
        <el-form-item><el-button type="primary" :loading="saving" @click="save">保存草稿</el-button></el-form-item>
      </el-form>
    </div>
  </div>
</template>

<script setup>
import { ElAlert, ElButton, ElDatePicker, ElForm, ElFormItem, ElInput, ElInputNumber, ElOption, ElSelect, ElSwitch } from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { paperOptions, listClasses, getExam, saveExam } from '../../api'

const route = useRoute()
const router = useRouter()
const papers = ref([])
const classes = ref([])
const legacyAssignment = ref(false)
const saving = ref(false)
const form = reactive({
  id: null, examName: '', paperId: null, startTime: '', endTime: '',
  durationMinutes: 60, allowSubmitMinutes: 0, resultVisible: 1, answerVisible: 0, classIds: [],
  antiCheatEnabled: 1, maxSwitchCount: 1, switchGraceSeconds: 0
})
async function save() {
  if (saving.value) return
  if (!form.examName || !form.paperId || !form.startTime || !form.endTime) return ElMessage.warning('请填写考试名称、试卷及起止时间')
  if (new Date(form.endTime.replace(' ', 'T')) <= new Date(form.startTime.replace(' ', 'T'))) return ElMessage.warning('结束时间必须晚于开始时间')
  if (form.allowSubmitMinutes > form.durationMinutes) return ElMessage.warning('最早交卷时间不能超过答题时长')
  if (!form.classIds.length) return ElMessage.warning('请至少指定一个班级')
  saving.value = true
  try {
    await saveExam({ ...form, maxSwitchCount: 1, switchGraceSeconds: 0 })
    ElMessage.success('已保存草稿，可在考试列表发布')
    await router.push('/admin/exams')
  } catch { /* 服务器验证失败时保留表单 */ } finally { saving.value = false }
}
onMounted(async () => {
  papers.value = (await paperOptions()).data
  classes.value = (await listClasses()).data.filter(c => c.status === 1)
  if (route.params.id) {
    const res = await getExam(route.params.id)
    const e = res.data.exam
    legacyAssignment.value = !res.data.classIds?.length && !!res.data.studentIds?.length
    Object.assign(form, {
      id: e.id, examName: e.examName, paperId: e.paperId, startTime: e.startTime, endTime: e.endTime,
      durationMinutes: e.durationMinutes, allowSubmitMinutes: e.allowSubmitMinutes,
      resultVisible: e.resultVisible, answerVisible: e.answerVisible, classIds: res.data.classIds || [],
      antiCheatEnabled: e.antiCheatEnabled ?? 0, maxSwitchCount: 1, switchGraceSeconds: 0
    })
  }
})
</script>
