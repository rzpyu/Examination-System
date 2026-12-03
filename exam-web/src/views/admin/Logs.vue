<template>
  <div>
    <div class="page-head"><div><h2>操作日志</h2></div></div>
    <div class="card">
      <p class="region-help">所属地区按离线 IP 库查询，仅供参考；局域网和代理地址无法推断使用者的实际地区。</p>
      <el-table :data="table.records">
        <el-table-column prop="username" label="用户" width="120" />
        <el-table-column label="来源 IP" width="180" show-overflow-tooltip><template #default="{ row }">{{ row.clientIp || '未记录' }}</template></el-table-column>
        <el-table-column label="所属地区" width="245"><template #default="{ row }"><el-tooltip :content="row.clientRegionNote || '无法识别地区'" placement="top"><div class="region-cell"><span>{{ row.clientRegion || '未知地区' }}</span><small v-if="row.clientIsp">{{ row.clientIsp }}</small></div></el-tooltip></template></el-table-column>
        <el-table-column prop="operation" label="操作" width="160" />
        <el-table-column prop="detail" label="详情" min-width="320" show-overflow-tooltip />
        <el-table-column prop="createdAt" label="时间" width="180" />
      </el-table>
      <el-pagination style="margin-top:12px" background layout="prev, pager, next" :total="table.total" v-model:current-page="query.page" @current-change="load" />
    </div>
  </div>
</template>

<script setup>
import { ElPagination, ElTable, ElTableColumn, ElTooltip } from 'element-plus'
import { onMounted, reactive } from 'vue'
import { logs } from '../../api'
const query = reactive({ page: 1, size: 10 })
const table = reactive({ records: [], total: 0 })
async function load() {
  const res = await logs(query)
  table.records = res.data.records
  table.total = res.data.total
}
onMounted(load)
</script>

<style scoped>
.region-help { color: #64748b; font-size: 13px; margin: 0 0 12px; line-height: 1.6; }
.region-cell { line-height: 1.5; overflow-wrap: anywhere; }
.region-cell small { display: block; color: #64748b; }
</style>
