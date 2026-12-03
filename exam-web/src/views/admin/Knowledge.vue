<template>
  <div>
    <div class="page-head">
      <div>
        <h2>章节与知识点</h2>
        <p>可用题只统计启用的题库题目；停用、回收站、固定卷及历史统计另列。空章节可连同空下级一次删除。</p>
      </div>
      <el-button type="primary" @click="open()">新增章节</el-button>
    </div>
    <div class="card">
      <el-tree :data="tree" node-key="id" default-expand-all :props="{ label: 'name' }">
        <template #default="{ data }">
          <span class="node">
            <span class="name">
              <el-tag v-if="isRoot(data)" size="small" type="primary" effect="plain">章节</el-tag>
              {{ data.name }} <small>（可用 {{ data.questionCount }} 题）</small>
              <el-tag v-if="data.disabledQuestionCount" size="small" type="warning">停用 {{ data.disabledQuestionCount }}</el-tag>
              <el-tag v-if="data.trashedQuestionCount" size="small" type="info">回收站 {{ data.trashedQuestionCount }}</el-tag>
              <el-tag v-if="data.fixedQuestionCount" size="small" type="info">固定卷 {{ data.fixedQuestionCount }}</el-tag>
              <el-tag v-if="data.otherQuestionCount" size="small" type="info">其他关联 {{ data.otherQuestionCount }}</el-tag>
              <el-tag v-if="data.statisticsCount" size="small" type="info">学情 {{ data.statisticsCount }}</el-tag>
            </span>
            <span>
              <el-button v-if="isRoot(data)" link type="primary" @click.stop="open({ parentId: data.id })">
                加知识点
              </el-button>
              <el-button link type="primary" @click.stop="$router.push({path:'/admin/questions',query:{knowledgeScopeId:data.id,status:'all'}})">查看题目</el-button>
              <el-button link type="primary" @click.stop="open(data)">编辑</el-button>
              <el-button link type="danger" :disabled="deleteLoading" @click.stop="remove(data)">删除</el-button>
            </span>
          </span>
        </template>
      </el-tree>
    </div>
    <el-dialog append-to-body v-model="deleteVisible" title="章节 / 知识点删除预检" width="min(680px,94vw)" :close-on-click-modal="false" :close-on-press-escape="!deleting" :show-close="!deleting">
      <p>「{{ deletion?.name }}」及 {{ Math.max(0,(deletion?.nodeCount || 1)-1) }} 个下级节点。</p>
      <el-descriptions :column="2" border><el-descriptions-item label="实际题目">{{ deletion?.actualQuestions }}</el-descriptions-item><el-descriptions-item label="停用 / 回收站">{{ deletion?.disabledQuestions }} / {{ deletion?.trashedQuestions }}</el-descriptions-item><el-descriptions-item label="固定卷题目">{{ deletion?.fixedQuestions }}</el-descriptions-item><el-descriptions-item label="历史作答 / 有效学情">{{ deletion?.historicalAnswers }} / {{ deletion?.validStatistics }}</el-descriptions-item></el-descriptions>
      <p>可自动清理无效关联 {{ deletion?.staleLinks }} 条、过期统计 {{ deletion?.staleStatistics }} 条。</p>
      <el-alert v-if="deletion?.canDelete" title="分支没有有效依赖，可以一次删除全部空下级；不会删除题目、答卷或成绩。" type="success" :closable="false"/>
      <el-alert v-for="reason in deletion?.blockers || []" :key="reason" :title="reason" type="warning" :closable="false"/>
      <p v-if="!deletion?.canDelete">可用题为 0 不代表无依赖。可查看各状态题目；管理员也可预检并备份清理全部关联数据。</p>
      <template #footer><el-button :disabled="deleting" @click="deleteVisible=false">关闭</el-button><el-button v-if="deletion?.actualQuestions" @click="viewAll">查看全部状态题目</el-button><CascadeCleanup v-if="deletion && !deletion.canDelete" type="knowledge" :ids="[deletion.id]" :disabled="deleting" @changed="cleanupChanged"/><el-button v-if="deletion?.canDelete" type="danger" :loading="deleting" @click="confirmDelete">删除空分支</el-button></template>
    </el-dialog>
    <el-dialog v-model="visible" :title="dialogTitle" width="420px">
      <el-form label-width="80px">
        <el-form-item :label="isRootForm ? '章节名称' : '名称'">
          <el-input v-model="form.name" :placeholder="isRootForm ? '例如：权限管理' : '例如：ACL 权限'" />
        </el-form-item>
        <el-form-item label="编码"><el-input v-model="form.code" placeholder="可选，如 linux" /></el-form-item>
        <el-form-item label="排序"><el-input-number v-model="form.sortNo" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="visible = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ElButton, ElDialog, ElForm, ElFormItem, ElInput, ElInputNumber, ElTag, ElTree,ElAlert,ElDescriptions,ElDescriptionsItem } from 'element-plus'
import CascadeCleanup from '../../components/CascadeCleanup.vue'
import { useRouter } from 'vue-router'
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { knowledgeTree, saveKnowledge, removeKnowledge,previewKnowledgeDelete } from '../../api'

const tree = ref([])
const visible = ref(false)
const deleteVisible=ref(false),deleteLoading=ref(false),deleting=ref(false),deletion=ref(null),router=useRouter()
const form = reactive({ id: null, parentId: 0, name: '', code: '', sortNo: 0 })

const isRoot = (data) => !data.parentId
const isRootForm = computed(() => !form.parentId)
const dialogTitle = computed(() => {
  if (isRootForm.value) return form.id ? '编辑章节' : '新增章节'
  return form.id ? '编辑知识点' : '新增知识点'
})

async function load() {
  const res = await knowledgeTree()
  tree.value = res.data
}
function open(row = {}) {
  Object.assign(form, { id: null, parentId: 0, name: '', code: '', sortNo: 0 }, row)
  visible.value = true
}
async function save() {
  if (!form.name?.trim()) {
    ElMessage.warning(isRootForm.value ? '请填写章节名称' : '请填写知识点名称')
    return
  }
  await saveKnowledge({
    id: form.id,
    parentId: form.parentId || 0,
    name: form.name.trim(),
    code: form.code,
    sortNo: form.sortNo
  })
  ElMessage.success('已保存')
  visible.value = false
  load()
}
async function remove(row) {
  if(deleteLoading.value)return
  deleteLoading.value=true
  try{deletion.value=(await previewKnowledgeDelete(row.id)).data;deleteVisible.value=true}catch{/* displayed error */}finally{deleteLoading.value=false}
}
async function confirmDelete(){if(deleting.value||!deletion.value?.canDelete)return;deleting.value=true;try{await removeKnowledge(deletion.value.id);ElMessage.success('已删除空分支，并清理无效关联');deleteVisible.value=false;await load()}catch{try{deletion.value=(await previewKnowledgeDelete(deletion.value.id)).data}catch{deleteVisible.value=false;await load().catch(()=>{})}}finally{deleting.value=false}}
function viewAll(){const node=deletion.value;deleteVisible.value=false;router.push({path:'/admin/questions',query:{knowledgeScopeId:node.id,status:'all'}})}
async function cleanupChanged(){deleteVisible.value=false;await load()}
onMounted(load)
</script>

<style scoped>
.node { flex: 1; display: flex; justify-content: space-between; padding-right: 8px; min-width:0; }
.name { display: inline-flex; align-items: center; gap: 8px; }
</style>
