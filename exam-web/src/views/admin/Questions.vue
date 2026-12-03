<template>
  <div>
    <div class="page-head">
      <div>
        <h2>题库</h2>
        <p>{{ query.knowledgeScopeId ? '关联范围模式：包含本分支全部状态、固定卷、历史分类和辅助知识点关联；可切换状态筛选。' : '章节 → 知识点 → 题目；按题型、难度维护，供随机组卷使用。固定导入卷题目不在常规题库列表。' }}</p>
      </div>
      <div class="actions">
        <el-button :loading="tplLoading" @click="downloadTemplate">下载模板</el-button>
        <el-button @click="openImport">Excel 导入</el-button>
        <el-button type="success" :disabled="!selected.length" @click="openExport">
          导出 PDF（已选 {{ selected.length }} 题）
        </el-button>
        <el-button type="primary" @click="openEditor()">新增题目</el-button>
      </div>
    </div>
    <div class="bank-workspace"><aside class="card bank-tree"><h3>章节与知识点</h3><el-button link @click="query.categoryId=null; query.knowledgePointId=null;query.knowledgeScopeId=null;search()">全部题目</el-button><el-tree :data="tree" node-key="id" default-expand-all :props="{label:'name'}" @node-click="selectNode"><template #default="{data}"><span>{{ data.name }}（{{ data.questionCount }}）</span></template></el-tree></aside><div class="card bank-table">
      <el-form inline>
        <el-select v-model="query.status" style="width:150px" @change="search"><el-option label="全部状态" :value="-1"/><el-option label="启用题目" :value="1"/><el-option label="停用题目" :value="2"/><el-option label="回收站" :value="0"/></el-select>
        <el-select v-model="query.type" clearable placeholder="题型" style="width:140px">
          <el-option v-for="t in QUESTION_TYPES" :key="t.v" :label="t.l" :value="t.v" />
        </el-select>
        <el-select v-model="query.categoryId" @change="query.knowledgePointId=null;query.knowledgeScopeId=null" clearable placeholder="全部章节" style="width:180px">
          <el-option v-for="c in cats" :key="c.id" :label="c.categoryName" :value="c.id" />
        </el-select>
        <el-select v-model="query.difficulty" clearable placeholder="全部难度" style="width:140px"><el-option v-for="d in [1,2,3]" :key="d" :label="['','基础','中等','较难'][d]" :value="d" /></el-select>
        <el-input v-model="query.keyword" placeholder="题干关键词" clearable style="width:220px" />
        <el-button type="primary" @click="search">查询</el-button>
      </el-form>
      <div v-if="selected.length" class="sel-bar">
        已选 {{ selected.length }} 题 ·
        <el-button link type="primary" @click="clearSelection">清空选择</el-button>
      </div>
      <el-table ref="tableRef" :data="table.records" row-key="id" @selection-change="onSelectionChange">
        <el-table-column type="selection" width="50" reserve-selection />
        <el-table-column label="序号" width="70"><template #default="{ $index }">{{ (query.page - 1) * query.size + $index + 1 }}</template></el-table-column>
        <el-table-column label="题型" width="100"><template #default="{ row }">{{ typeLabel(row.questionType) }}</template></el-table-column>
        <el-table-column prop="content" label="题干" show-overflow-tooltip><template #default="{row}">{{ row.content || '（图片题干）' }}<span v-if="row.contentImageIds?.length"> [含{{ row.contentImageIds.length }}张图片]</span></template></el-table-column>
        <el-table-column prop="chapterName" label="章节" width="140" />
        <el-table-column prop="difficulty" label="难度" width="70" />
        <el-table-column label="知识点"><template #default="{ row }">{{ row.primaryKnowledgePointName || (row.knowledgePointNames || []).join('、') }}</template></el-table-column>
        <el-table-column prop="defaultScore" label="默认分" width="90" />
        <el-table-column label="状态 / 来源" width="120"><template #default="{row}">{{ ['回收站','启用','停用'][row.status] }} / {{ row.sourceType==='PAPER'?'固定卷':'题库' }}</template></el-table-column>
        <el-table-column label="操作" min-width="360">
          <template #default="{ row }">
            <el-button v-if="row.status===1 && row.sourceType!=='PAPER'" link type="primary" @click="openEditor(row.id)">编辑</el-button>
            <ResourceLifecycleActions v-if="row.sourceType!=='PAPER'" type="questions" :id="row.id" :status="row.status" :title="row.content" @changed="load"/>
            <span v-else>固定卷题目，请在所属试卷中维护</span>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination style="margin-top:12px" background layout="prev, pager, next" :total="table.total" v-model:current-page="query.page" @current-change="load" />
    </div></div>

    <!-- Excel 导入 -->
    <el-dialog v-model="importVisible" title="Excel 导入题库" width="520px" :close-on-click-modal="false">
      <p class="hint">请先「下载模板」，按模板格式填写后上传 .xlsx 文件；每行一题，题型支持单选 / 多选 / 判断 / 填空 / 简答 / 关键词解释 / 命令考察。</p>
      <el-form label-position="top">
        <el-form-item label="默认知识点（Excel 未填知识点的行使用）">
          <el-tree-select
            v-model="importForm.defaultKnowledgePointId"
            :data="tree"
            :props="{ label: 'name', value: 'id', children: 'children' }"
            check-strictly
            clearable
            filterable
            placeholder="可不选"
            style="width:100%"
          />
        </el-form-item>
        <el-form-item>
          <el-upload :show-file-list="false" accept=".xlsx,.xls" :http-request="onImport">
            <el-button type="primary" :loading="importing">{{ importing ? '导入中…' : '选择文件并导入' }}</el-button>
          </el-upload>
        </el-form-item>
      </el-form>
    </el-dialog>

    <!-- 导入结果 -->
    <el-dialog v-model="resultVisible" title="导入结果" width="620px" @closed="load">
      <el-result
        v-if="importResult"
        :icon="importResult.failed > 0 ? 'warning' : 'success'"
        :title="`共 ${importResult.total} 行，成功 ${importResult.success}，失败 ${importResult.failed}`"
      />
      <el-table v-if="importResult && importResult.failed > 0" :data="importResult.errors" max-height="320" size="small">
        <el-table-column prop="rowNo" label="Excel 行号" width="110" />
        <el-table-column prop="message" label="失败原因" show-overflow-tooltip />
      </el-table>
      <template #footer>
        <el-button type="primary" @click="resultVisible = false">知道了</el-button>
      </template>
    </el-dialog>

    <!-- 导出 PDF -->
    <el-dialog v-model="exportVisible" title="导出 PDF" width="460px">
      <p class="hint">将导出已选的 {{ selected.length }} 道题目。</p>
      <el-form label-width="120px">
        <el-form-item label="标题"><el-input v-model="exportForm.title" /></el-form-item>
        <el-form-item label="附带答案与解析"><el-switch v-model="exportForm.withAnswer" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="exportVisible = false">取消</el-button>
        <el-button type="primary" :loading="exporting" @click="doExport">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ElButton, ElDialog, ElForm, ElFormItem, ElInput, ElOption, ElPagination, ElResult, ElSelect, ElSwitch, ElTable, ElTableColumn, ElTree, ElTreeSelect, ElUpload } from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  pageQuestions, listCategories, removeQuestion, knowledgeTree,
  downloadQuestionTemplate, importQuestions, exportQuestionsPdf
} from '../../api'
import ResourceLifecycleActions from '../../components/ResourceLifecycleActions.vue'
import { QUESTION_TYPES, typeLabel } from '../../utils/questionTypes'
import { downloadBlob, blobErrorMessage, safeFileName } from '../../utils/download'

const route = useRoute()
const router = useRouter()
const initialPage = Number(route.query.page)
const initialCategoryId = Number(route.query.categoryId)
const query = reactive({
  page: Number.isInteger(initialPage) && initialPage > 0 ? initialPage : 1,
  size: 10,
  status:route.query.status==='all'?-1:([0,1,2,-1].includes(Number(route.query.status))?Number(route.query.status):1),
  knowledgeScopeId:route.query.knowledgeScopeId?Number(route.query.knowledgeScopeId):null,
  type: route.query.type || '',
  categoryId: Number.isInteger(initialCategoryId) && initialCategoryId > 0 ? initialCategoryId : null,
  knowledgePointId:route.query.knowledgePointId?Number(route.query.knowledgePointId):null,
  difficulty:null,
  keyword: route.query.keyword || ''
})
const table = reactive({ records: [], total: 0 })
const cats = ref([])
const tree = ref([])
const tableRef = ref()
const selected = ref([])

const tplLoading = ref(false)
const importVisible = ref(false)
const importing = ref(false)
const importForm = reactive({ defaultKnowledgePointId: null })
const resultVisible = ref(false)
const importResult = ref(null)
const exportVisible = ref(false)
const exporting = ref(false)
const exportForm = reactive({ title: '云计算题库练习', withAnswer: false })

let loadVersion=0
async function load() {
  const version=++loadVersion
  try { const res = await pageQuestions({...query})
  if(version!==loadVersion)return
  table.records = res.data.records
  table.total = res.data.total } catch {/* request error already displayed */}
}
function selectNode(n) { query.knowledgeScopeId=null;if(n.nodeType==='CHAPTER'){query.categoryId=n.id;query.knowledgePointId=null} else {query.categoryId=null;query.knowledgePointId=n.id} search() }
function search() {
  query.page = 1
  load()
}
function openEditor(id) {
  router.push({
    path: id ? `/admin/questions/edit/${id}` : '/admin/questions/edit',
    query: {
      page: String(query.page),
      ...(query.type ? { type: query.type } : {}),
      ...(query.categoryId ? { categoryId: String(query.categoryId) } : {}),
      ...(query.knowledgePointId ? { knowledgePointId: String(query.knowledgePointId) } : {}),
      ...(query.knowledgeScopeId ? { knowledgeScopeId: String(query.knowledgeScopeId) } : {}),
      ...(query.keyword ? { keyword: query.keyword } : {})
    }
  })
}
function onSelectionChange(rows) {
  selected.value = rows
}
function clearSelection() {
  tableRef.value?.clearSelection()
}

async function downloadTemplate() {
  tplLoading.value = true
  try {
    const res = await downloadQuestionTemplate()
    const err = await blobErrorMessage(res)
    if (err) return ElMessage.error(err)
    downloadBlob(res, '题库导入模板.xlsx')
  } finally {
    tplLoading.value = false
  }
}

async function openImport() {
  importForm.defaultKnowledgePointId = null
  importVisible.value = true
  if (!tree.value.length) tree.value = (await knowledgeTree()).data
}
// el-upload 的 http-request：拿到原始 File 后交给后端解析
async function onImport({ file }) {
  importing.value = true
  try {
    const res = await importQuestions(file, importForm.defaultKnowledgePointId)
    importResult.value = { total: 0, success: 0, failed: 0, errors: [], ...(res.data || {}) }
    importVisible.value = false
    resultVisible.value = true
  } finally {
    importing.value = false
  }
}

function openExport() {
  if (!selected.value.length) return
  exportVisible.value = true
}
async function doExport() {
  const title = (exportForm.title || '').trim() || '云计算题库练习'
  exporting.value = true
  try {
    const res = await exportQuestionsPdf({
      ids: selected.value.map(s => s.id),
      title,
      withAnswer: exportForm.withAnswer
    })
    const err = await blobErrorMessage(res)
    if (err) return ElMessage.error(err)
    downloadBlob(res, `${safeFileName(title, '云计算题库练习')}.pdf`)
    ElMessage.success('已导出')
    exportVisible.value = false
  } finally {
    exporting.value = false
  }
}

onMounted(async () => {
  cats.value = (await listCategories()).data
  tree.value=(await knowledgeTree()).data
  load()
})
</script>

<style scoped>
.bank-workspace{display:grid;grid-template-columns:260px minmax(0,1fr);gap:16px}.bank-tree{overflow:auto}.bank-table{min-width:0}@media(max-width:1000px){.bank-workspace{grid-template-columns:1fr}}
.actions { display: flex; gap: 8px; flex-wrap: wrap; justify-content: flex-end; }
.sel-bar { margin: 4px 0 8px; color: var(--muted); font-size: 13px; display: flex; align-items: center; gap: 4px; }
.hint { margin: 0 0 12px; color: var(--muted); font-size: 13px; line-height: 1.6; }
</style>
