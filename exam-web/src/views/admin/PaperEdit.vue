<template>
  <div>
    <div class="page-head">
      <div><h2>{{ readonly ? (paperType==='RANDOM'?'题库随机卷':'固定导入卷') : form.id ? '编辑试卷' : '手动出题 / 组卷' }}</h2></div>
      <el-button @click="$router.back()">返回</el-button>
    </div>
    <div class="card" :inert="saving || !ready">
      <el-form inline :disabled="readonly">
        <el-form-item label="试卷名"><el-input v-model="form.paperName" aria-label="手动试卷名" maxlength="200" style="width:280px" /></el-form-item>
        <el-form-item label="及格分"><el-input-number aria-label="手动试卷及格分" v-model="form.passScore" :min="0" :max="999999.99" :precision="2" /></el-form-item>
      </el-form>
      <p role="status">已选题 {{ form.questions.length }} 道，总分 {{ total }} 分</p><template v-if="!readonly"><p>直接编写的题目仅用于本试卷，也可以从题库选题；两种方式可混合使用。调整顺序、分值后点击“保存试卷”。</p><el-button type="primary" @click="openManual()">直接编写题目</el-button><p v-if="draftNotice" class="draft-notice" role="status">{{ draftNotice }}</p></template>
      <el-table :data="form.questions">
        <el-table-column type="index" width="50" />
        <el-table-column prop="content" label="题干" show-overflow-tooltip />
        <el-table-column label="题型" width="100"><template #default="{ row }">{{ typeLabel(row.questionType) }}</template></el-table-column>
        <el-table-column label="分值" width="140">
          <template #default="{ row }"><el-input-number :disabled="readonly" v-model="row.questionScore" :min="0.01" :max="9999" :precision="2" size="small" /></template>
        </el-table-column>
        <el-table-column v-if="!readonly" label="题目来源" width="110"><template #default="{row}">{{ row.question || row.sourceType==='PAPER' ? '手动/试卷专用' : '题库引用' }}</template></el-table-column><el-table-column v-if="!readonly" label="维护题目" width="110"><template #default="{row,$index}"><el-button v-if="row.question" link type="primary" @click="openManual($index)">编辑题目</el-button><el-button v-else-if="copied || row.sourceType==='PAPER'" link type="primary" @click="router.push({path:`/admin/questions/edit/${row.questionId}`,query:{paperId:form.id}})">编辑题目</el-button></template></el-table-column>
        <el-table-column v-if="!readonly" label="排序" width="130"><template #default="{$index}"><el-button link :disabled="$index===0" @click="move($index,-1)">上移</el-button><el-button link :disabled="$index===form.questions.length-1" @click="move($index,1)">下移</el-button></template></el-table-column><el-table-column v-if="!readonly" width="80"><template #default="{ $index }"><el-button link @click="form.questions.splice($index,1)">移除</el-button></template></el-table-column>
      </el-table>
      <template v-if="!readonly"><el-button type="primary" style="margin:16px 0" :loading="saving" @click="save">保存试卷</el-button>
      <el-divider />
      <h3>从题库添加</h3>
      <el-form inline>
        <el-select v-model="q.type" clearable placeholder="题型" style="width:140px">
          <el-option v-for="t in QUESTION_TYPES" :key="t.v" :label="t.l" :value="t.v" />
        </el-select>
        <el-input v-model="q.keyword" placeholder="关键词" clearable style="width:200px" />
        <el-button @click="search(true)">查询</el-button>
      </el-form>
      <el-table :data="bank">
        <el-table-column prop="content" label="题干" show-overflow-tooltip />
        <el-table-column label="题型" width="100"><template #default="{ row }">{{ typeLabel(row.questionType) }}</template></el-table-column>
        <el-table-column width="100">
          <template #default="{ row }"><el-button link type="primary" :disabled="form.questions.some(x=>x.questionId===row.id)" @click="add(row)">{{ form.questions.some(x=>x.questionId===row.id)?'已加入':'加入' }}</el-button></template>
        </el-table-column>
      </el-table><el-pagination style="margin-top:12px" layout="prev,pager,next" :total="bankTotal" :page-size="q.size" v-model:current-page="q.page" @current-change="search(false)"/></template>
      <el-alert v-if="readonly" title="试卷已按来源保存。请新建导入或重新随机组卷来调整题目，历史考试使用原卷。" type="info" :closable="false" />
      <el-table v-if="distribution.length" :data="distribution"><el-table-column prop="chapterName" label="章节"/><el-table-column prop="knowledgePointName" label="知识点"/><el-table-column label="题型"><template #default="{row}">{{ typeLabel(row.questionType) }}</template></el-table-column><el-table-column prop="difficulty" label="难度"/><el-table-column prop="required" label="题量"/></el-table>
    </div>
    <el-dialog append-to-body v-model="manualVisible" title="直接编写题目" width="min(1000px,96vw)" :close-on-click-modal="false" :before-close="closeManual"><ManualPaperQuestion v-if="manualVisible" :key="manualKey" ref="manualEditor" :initial="manualInitial" @apply="applyManual"/></el-dialog>
  </div>
</template>

<script setup>
import {ElAlert,ElButton,ElDialog,ElDivider,ElForm,ElFormItem,ElInput,ElInputNumber,ElMessage,ElMessageBox,ElOption,ElPagination,ElSelect,ElTable,ElTableColumn} from 'element-plus'
import {computed,onMounted,onBeforeUnmount,reactive,ref,watch} from 'vue'
import {onBeforeRouteLeave,useRoute,useRouter} from 'vue-router'
import {getPaper,savePaper,pageQuestions} from '../../api'
import {QUESTION_TYPES,typeLabel} from '../../utils/questionTypes'
import {useUserStore} from '../../stores/user'
import ManualPaperQuestion from '../../components/ManualPaperQuestion.vue'
const route=useRoute(),router=useRouter(),user=useUserStore()
const form=reactive({id:null,paperName:'',passScore:70,questions:[]}),q=reactive({type:'',keyword:'',page:1,size:20})
const bank=ref([]),bankTotal=ref(0),copied=ref(false),readonly=ref(false),paperType=ref('FIXED'),distribution=ref([]),saving=ref(false),ready=ref(false),draftNotice=ref('')
const manualVisible=ref(false),manualKey=ref(0),manualInitial=ref(null),manualEditor=ref();let manualIndex=-1,baseline='',allowLeave=false,serverBase=''
const draftKey='xxhf-manual-paper-v1:'+user.user?.userId+':'+(route.params.id||'new')
const total=computed(()=>form.questions.reduce((n,i)=>n+Math.round(Number(i.questionScore||0)*100),0)/100)
const snapshot=()=>JSON.stringify(form)
function move(i,d){const row=form.questions.splice(i,1)[0];form.questions.splice(i+d,0,row)}
function openManual(index=-1){if(form.questions.length>=200&&index<0)return ElMessage.warning('每卷最多200道题');manualIndex=index;manualInitial.value=index<0?null:{...form.questions[index].question,defaultScore:form.questions[index].questionScore};manualKey.value++;manualVisible.value=true}
async function closeManual(done){if(manualEditor.value?.blocked)return ElMessage.warning('请先完成或取消图片导入');if(manualEditor.value?.hasChanges()){try{await ElMessageBox.confirm('本次题目编辑尚未加入试卷，确认放弃并关闭？','未加入的题目',{type:'warning',closeOnClickModal:false})}catch{return}}done()}
function applyManual(question){const row={question,content:question.content,questionType:question.questionType,questionScore:question.defaultScore,sourceType:'PAPER'};if(manualIndex<0)form.questions.push(row);else form.questions.splice(manualIndex,1,row);manualVisible.value=false;ElMessage.success('已加入编辑中的试卷，请保存试卷')}
function add(row){if(form.questions.some(x=>x.questionId===row.id))return;if(form.questions.length>=200)return ElMessage.warning('每卷最多200道题');form.questions.push({questionId:row.id,content:row.content,questionType:row.questionType,sourceType:'BANK',questionScore:Number(row.defaultScore||5)})}
async function search(reset=true){if(reset)q.page=1;const res=await pageQuestions({...q});bank.value=res.data.records;bankTotal.value=res.data.total}
watch(form,()=>{if(!ready.value||readonly.value||allowLeave)return;try{sessionStorage.setItem(draftKey,JSON.stringify({serverBase,form}));draftNotice.value='编辑草稿已暂存本标签页，点击保存试卷后才提交服务器。'}catch{draftNotice.value='浏览器草稿保存失败，请勿关闭页面，及时保存试卷。'}},{deep:true,flush:'sync'})
async function save(){
 if(saving.value||!ready.value)return
 if(!form.paperName.trim())return ElMessage.warning('请填写试卷名')
 if(!form.questions.length)return ElMessage.warning('试卷至少包含一道题')
 if(form.questions.some(x=>!Number.isFinite(x.questionScore)||x.questionScore<=0))return ElMessage.warning('请填写每题的有效分值')
 if(!Number.isFinite(form.passScore)||form.passScore<0||form.passScore>total.value)return ElMessage.warning('及格分须在0至总分之间')
 saving.value=true
 try{await savePaper({id:form.id,paperName:form.paperName.trim(),passScore:form.passScore,questions:form.questions.map((x,i)=>({questionId:x.questionId,question:x.question,questionScore:x.questionScore,sortNo:i+1}))});allowLeave=true;try{sessionStorage.removeItem(draftKey)}catch{ElMessage.warning('试卷已提交，但本地草稿未能清除，下次打开请核对')};ElMessage.success('试卷已保存');router.push('/admin/papers')}catch{/* Keep all content on failed save. */}finally{saving.value=false}
}
onMounted(async()=>{
 try{
 if(route.params.id){const res=await getPaper(route.params.id);readonly.value=!['BANK_MANUAL','COPY'].includes(res.data.paper.origin);copied.value=res.data.paper.origin==='COPY';paperType.value=res.data.paper.paperType;try{distribution.value=JSON.parse(res.data.paper.generationRule||'{}').distribution?.cells||[]}catch{};Object.assign(form,{id:res.data.paper.id,paperName:res.data.paper.paperName,passScore:res.data.paper.passScore,questions:res.data.questions})}
 serverBase=JSON.stringify({id:form.id,name:form.paperName,pass:form.passScore,items:form.questions.map(x=>[x.questionId,x.questionScore,x.sortNo])});baseline=snapshot()
 if(!readonly.value){try{const raw=sessionStorage.getItem(draftKey);if(raw){const d=JSON.parse(raw);if(d.serverBase===serverBase){const fresh=new Map(form.questions.map(x=>[x.questionId,x]));d.form.questions=d.form.questions.map(x=>x.questionId&&fresh.has(x.questionId)?{...x,content:fresh.get(x.questionId).content,sourceType:fresh.get(x.questionId).sourceType}:x);Object.assign(form,d.form);draftNotice.value='已恢复本标签页未提交的试卷草稿。'}else{draftNotice.value='服务器试卷已变化，旧草稿未自动覆盖；请核对当前试卷。'}}}catch{draftNotice.value='草稿读取失败，已保留服务器原卷。'}}
 ready.value=true;if(!readonly.value)await search()
 }catch{ElMessage.error('试卷加载失败，请刷新重试')}
})
const pendingManual=()=>manualVisible.value&&manualEditor.value?.hasChanges()
onBeforeRouteLeave(async()=>{if(allowLeave)return true;if(saving.value)return false;if(pendingManual()){ElMessage.warning('请先将正在编写的题目加入试卷，或关闭题目弹窗并确认放弃');return false}if(allowLeave||!ready.value||readonly.value||snapshot()===baseline)return true;try{await ElMessageBox.confirm('试卷有未提交的修改，已尝试暂存本标签页草稿。确认离开？返回本页可继续编辑。','未保存的试卷',{confirmButtonText:'离开并保留草稿',cancelButtonText:'继续编辑',closeOnClickModal:false});return true}catch{return false}})
function beforeUnload(e){if(pendingManual()||(ready.value&&!readonly.value&&!allowLeave&&snapshot()!==baseline)){e.preventDefault();e.returnValue=''}}
window.addEventListener('beforeunload',beforeUnload);onBeforeUnmount(()=>window.removeEventListener('beforeunload',beforeUnload))
</script>
<style scoped>.draft-notice{color:var(--muted);font-size:13px}p{line-height:1.7}</style>
