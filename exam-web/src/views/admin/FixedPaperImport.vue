<template>
  <div>
    <div class="page-head"><div><h2>导入固定试卷</h2><p>已有班级试卷可直接使用，不需要先录入知识点或题库。</p></div><el-button @click="$router.push('/admin/papers')">返回试卷</el-button></div>
    <div class="card">
      <el-form label-width="90px"><el-form-item label="试卷名称" required><el-input v-model.trim="name" maxlength="200" /></el-form-item></el-form>
      <div class="actions"><el-button @click="template('excel')">下载 Excel 模板</el-button><el-button @click="template('word')">下载 Word 模板</el-button><el-upload :show-file-list="false" accept=".xlsx,.xls,.docx" :http-request="upload"><el-button type="primary" :loading="loading">选择文件并预览</el-button></el-upload></div>
      <p>支持 Excel .xlsx/.xls、Word .docx，文件不超过 10MB、每卷最多 200 题。Excel/Word 表格按模板填写；Word 段落可使用“【单选题】”“1. 题干”“A. 选项”“答案：A”“分值：5”。扫描图片与旧版 .doc 请先转换。</p>
      <el-alert title="先核对预览再确认。导入题目只属于固定试卷，不会混入题库或随机抽题范围。" type="info" :closable="false" />
      <template v-if="preview">
        <h3>预览：{{ preview.rows.length }} 题，正确解析 {{ preview.validCount }} 题，待修正 {{ preview.errorCount }} 题</h3>
        <el-alert v-if="preview.errorCount" title="存在解析错误，请修正源文件后重新上传；当前不会创建任何试卷或题目。" type="error" :closable="false" />
        <el-table :data="preview.rows" max-height="600">
          <el-table-column prop="rowNo" label="序号" width="70" />
          <el-table-column label="题型" width="100"><template #default="{row}">{{ row.question ? typeLabel(row.question.questionType) : '待修正' }}</template></el-table-column>
          <el-table-column label="题干 / 错误" min-width="240"><template #default="{row}">{{ row.error || row.question?.content }}<ul v-if="row.question?.options"><li v-for="o in row.question.options" :key="o.optionKey">{{ o.optionKey }}. {{ o.optionContent }}{{ o.isCorrect ? '（正确）' : '' }}</li></ul></template></el-table-column>
          <el-table-column label="答案 / 参考答案" min-width="180"><template #default="{row}">{{ row.question?.correctAnswer }}</template></el-table-column>
          <el-table-column label="分值" width="90"><template #default="{row}">{{ row.question?.defaultScore }}</template></el-table-column>
        </el-table>
        <el-form inline style="margin-top:20px"><el-form-item label="总分">{{ total }}</el-form-item><el-form-item label="及格分"><el-input-number v-model="passScore" :min="0" :max="total" :precision="2" /></el-form-item></el-form>
        <el-button type="primary" :disabled="!name || preview.errorCount > 0" :loading="saving" @click="save">确认创建固定试卷</el-button>
      </template>
    </div>
  </div>
</template>
<script setup>
import { ElAlert, ElButton, ElForm, ElFormItem, ElInput, ElInputNumber, ElTable, ElTableColumn, ElUpload } from 'element-plus'
import {ref,computed} from 'vue'
import {useRouter} from 'vue-router'
import {ElMessage} from 'element-plus'
import {previewFixedPaper,confirmFixedPaper,paperImportTemplate} from '../../api'
import {downloadBlob,blobErrorMessage} from '../../utils/download'
import {typeLabel} from '../../utils/questionTypes'
const router=useRouter(),name=ref(''),preview=ref(null),passScore=ref(0),loading=ref(false),saving=ref(false)
const total=computed(()=>preview.value?.rows.reduce((n,r)=>n+Number(r.question?.defaultScore||0),0)||0)
async function template(format){const res=await paperImportTemplate(format);const error=await blobErrorMessage(res);if(error)return ElMessage.error(error);downloadBlob(res,`固定试卷模板.${format==='word'?'docx':'xlsx'}`)}
async function upload({file}){loading.value=true;preview.value=null;try{preview.value=(await previewFixedPaper(file)).data;passScore.value=Math.round(total.value*60)/100;if(!name.value)name.value=file.name.replace(/\.[^.]+$/,'')}finally{loading.value=false}}
async function save(){if(saving.value)return;saving.value=true;try{const res=await confirmFixedPaper({paperName:name.value,passScore:passScore.value,format:preview.value.format,questions:preview.value.rows.map(r=>r.question)});ElMessage.success('固定试卷已创建，可用于发布考试');router.push('/admin/papers/edit/'+res.data)}finally{saving.value=false}}
</script>
<style scoped>.actions{display:flex;gap:12px;flex-wrap:wrap}.card>p{color:var(--muted);line-height:1.7}ul{padding-left:20px;line-height:1.6}</style>
