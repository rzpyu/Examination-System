<template>
  <div>
    <div class="page-head">
      <div><h2>试卷</h2><p>支持手动出题、题库选题、固定导入和随机组卷，可用于班级考试</p></div>
      <div><el-button type="primary" @click="$router.push('/admin/papers/edit')">手动出题</el-button><el-button @click="$router.push('/admin/papers/import')">导入固定试卷</el-button><el-button type="primary" @click="$router.push('/admin/papers/random')">随机组卷</el-button></div>
    </div>
    <div class="card">
      <el-select v-model="query.status" style="width:150px;margin-right:10px" @change="query.page=1;load()"><el-option label="启用试卷" :value="1"/><el-option label="停用试卷" :value="2"/><el-option label="回收站" :value="0"/></el-select>
      <el-input v-model="query.keyword" placeholder="试卷名" clearable style="width:220px;margin-bottom:12px" @change="load" />
      <el-table :data="table.records">
        <el-table-column prop="paperName" label="名称" />
        <el-table-column label="试卷类型" width="120"><template #default="{row}">{{ row.paperType==='RANDOM'?'题库随机卷':'固定试卷' }}</template></el-table-column>
        <el-table-column label="来源" width="140"><template #default="{row}">{{ ({IMPORT_EXCEL:'Excel 导入',IMPORT_WORD:'Word 导入',BANK_RANDOM:'题库随机',BANK_MANUAL:'手动组卷',COPY:'独立副本'})[row.origin] || row.origin }}</template></el-table-column>
        <el-table-column prop="questionCount" label="题量" width="90" />
        <el-table-column prop="totalScore" label="总分" width="90" />
        <el-table-column prop="passScore" label="及格分" width="90" />
        <el-table-column label="操作" min-width="380">
          <template #default="{ row }">
            <el-button link type="primary" @click="$router.push(`/admin/papers/edit/${row.id}`)">{{ ['BANK_MANUAL','COPY'].includes(row.origin) ? '编辑' : '查看' }}</el-button>
            <ResourceLifecycleActions type="papers" :id="row.id" :status="row.status" :title="row.paperName" @changed="load"/>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination style="margin-top:12px" background layout="prev, pager, next" :total="table.total" v-model:current-page="query.page" @current-change="load" />
    </div>
  </div>
</template>

<script setup>
import { ElButton, ElInput, ElPagination, ElSelect,ElOption, ElTable, ElTableColumn } from 'element-plus'
import { onMounted, reactive } from 'vue'
import { ElMessageBox } from 'element-plus'
import ResourceLifecycleActions from '../../components/ResourceLifecycleActions.vue'
import { pagePapers, removePaper } from '../../api'
const query = reactive({ page: 1, size: 10, keyword: '',status:1 })
const table = reactive({ records: [], total: 0 })
let loadVersion=0
async function load() {
  const version=++loadVersion
  try { const res = await pagePapers({...query})
  if(version!==loadVersion)return
  table.records = res.data.records
  table.total = res.data.total } catch {/* displayed error */}
}
onMounted(load)
</script>
