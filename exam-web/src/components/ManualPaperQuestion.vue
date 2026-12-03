<template>
  <el-form label-width="100px" :inert="switching">
    <el-form-item label="题型"><el-radio-group :model-value="form.questionType" @update:model-value="switchType" :disabled="switching || blocked"><el-radio-button v-for="t in QUESTION_TYPES" :key="t.v" :label="t.v">{{ t.l }}</el-radio-button></el-radio-group></el-form-item>
    <p class="hint">直接编写的题目仅用于本试卷，无需先建立题库或知识点；填空、简答、关键词解释由教师人工阅卷。</p>
    <el-form-item label="题干"><el-input v-model="form.content" aria-label="手动题干" type="textarea" :rows="4" maxlength="30000"/><QuestionImageEditor v-model="form.contentImageIds" label="手动题干图片" @state="imageState"/></el-form-item>
    <el-form-item v-if="choice" label="选项"><div class="options"><div v-for="(o,i) in form.options" :key="i" class="option"><el-input v-model="o.optionKey" aria-label="选项编号" style="width:65px"/><el-input v-model="o.optionContent" :aria-label="'手动选项'+(i+1)"/><el-checkbox :model-value="o.isCorrect===1" @change="v=>correct(i,v)">正确</el-checkbox><el-button link :disabled="blocked" @click="form.options.splice(i,1)">删除</el-button><QuestionImageEditor v-model="o.imageIds" :label="'手动选项图片'+(i+1)" @state="imageState"/></div><el-button :disabled="blocked || form.options.length>=8" @click="addOption">添加选项</el-button></div></el-form-item>
    <el-form-item v-else label="标准/参考答案"><el-input v-model="form.correctAnswer" aria-label="手动参考答案" type="textarea" :rows="3"/></el-form-item>
    <template v-if="form.questionType==='COMMAND'"><el-form-item label="判定规则"><el-select v-model="form.commandRule.mode"><el-option label="忽略首尾空白" value="TRIM"/><el-option label="精确匹配" value="EXACT"/></el-select><span class="hint">区分大小写，只判定文本，不执行命令</span></el-form-item><el-form-item label="等价命令"><div><div v-for="(_,i) in form.commandRule.alternatives" :key="i" class="option"><el-input v-model="form.commandRule.alternatives[i]"/><el-button link @click="form.commandRule.alternatives.splice(i,1)">删除</el-button></div><el-button :disabled="form.commandRule.alternatives.length>=10" @click="form.commandRule.alternatives.push('')">添加等价命令</el-button></div></el-form-item></template>
    <el-form-item label="解析"><el-input v-model="form.analysis" aria-label="手动解析" type="textarea"/><QuestionImageEditor v-model="form.analysisImageIds" label="手动解析图片" @state="imageState"/></el-form-item>
    <el-form-item label="分值"><el-input-number v-model="form.defaultScore" aria-label="手动题分值" :min="0.01" :max="9999" :precision="2"/></el-form-item>
    <el-form-item><el-button type="primary" :disabled="blocked || switching" @click="apply">加入试卷</el-button><span class="hint">加入后点击“保存试卷”才提交服务器。</span></el-form-item>
  </el-form>
</template>
<script setup>
import {ElButton,ElCheckbox,ElForm,ElFormItem,ElInput,ElInputNumber,ElMessage,ElMessageBox,ElOption,ElRadioButton,ElRadioGroup,ElSelect} from 'element-plus'
import {computed,reactive,ref} from 'vue'
import {QUESTION_TYPES,isChoice} from '../utils/questionTypes'
import {createQuestionDrafts,questionTemplate,questionSnapshot} from '../utils/questionDrafts'
import QuestionImageEditor from './QuestionImageEditor.vue'
const props=defineProps({initial:{type:Object,default:null}}),emit=defineEmits(['apply'])
const form=reactive(props.initial?JSON.parse(JSON.stringify(props.initial)):questionTemplate('SINGLE')),drafts=createQuestionDrafts(form),switching=ref(false),images=reactive(new Map()),savedTypeDraft=ref(false)
const choice=computed(()=>isChoice(form.questionType)),blocked=computed(()=>[...images.values()].some(s=>s.busy||s.error))
function imageState(s){if(s.busy||s.error)images.set(s.key,s);else images.delete(s.key)}
async function switchType(type){
  if(type===form.questionType||switching.value||blocked.value)return
  switching.value=true
  try{
    if(drafts.dirty(form)){
      try{await ElMessageBox.confirm('当前题型有未保存内容。保存草稿后切换，或放弃本题型修改；关闭提示则取消切换。','未保存的修改',{confirmButtonText:'保存草稿并切换',cancelButtonText:'放弃修改并切换',distinguishCancelAndClose:true,closeOnClickModal:false});drafts.save(form);savedTypeDraft.value=true}
      catch(action){if(action!=='cancel')return;Object.assign(form,drafts.discard())}
    }
    const next=drafts.activate(type,form);if(next)Object.assign(form,next)
  }finally{switching.value=false}
}
function correct(i,v){if(form.questionType!=='MULTIPLE')form.options.forEach((o,j)=>o.isCorrect=j===i&&v?1:0);else form.options[i].isCorrect=v?1:0}
function addOption(){form.options.push({optionKey:'ABCDEFGH'[form.options.length]||'X',optionContent:'',isCorrect:0,imageIds:[]})}
function apply(){
  if(blocked.value)return ElMessage.warning('请先完成或取消图片导入')
  if(!form.content.trim()&&!form.contentImageIds.length)return ElMessage.warning('请填写题干或导入题干图片')
  if(choice.value){const keys=form.options.map(o=>o.optionKey),correct=form.options.filter(o=>o.isCorrect===1).length;if(form.options.length<2||new Set(keys).size!==keys.length||form.options.some(o=>!o.optionKey.trim()||(!o.optionContent.trim()&&!o.imageIds?.length)))return ElMessage.warning('请填写至少两个完整且编号不同的选项');if(form.questionType==='MULTIPLE'?correct<2:correct!==1)return ElMessage.warning('单选/判断须有一个正确答案，多选至少两个')}
  else if(!form.correctAnswer.trim())return ElMessage.warning('请填写标准或参考答案')
  if(!form.defaultScore||form.defaultScore<=0)return ElMessage.warning('请填写有效分值')
  emit('apply',questionSnapshot(form))
}
defineExpose({hasChanges:()=>savedTypeDraft.value||drafts.dirty(form),blocked})
</script>
<style scoped>.hint{color:var(--muted);font-size:13px;line-height:1.6}.options{width:100%}.option{display:flex;gap:8px;flex-wrap:wrap;margin-bottom:12px}.option>.el-input:not(:first-child){flex:1;min-width:160px}.option>.image-editor{flex-basis:100%}</style>
