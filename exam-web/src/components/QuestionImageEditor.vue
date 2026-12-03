<template>
  <div class="image-editor">
    <input ref="input" type="file" accept=".png,.jpg,.jpeg,image/png,image/jpeg" :aria-label="label" class="file-input" @change="upload" />
    <div v-for="(id,index) in modelValue" :key="id" class="image-item">
      <QuestionImages :ids="[id]" :context="context" />
      <div><el-button size="small" :disabled="busy" @click="choose(index)">替换</el-button><el-button size="small" type="danger" plain :disabled="busy" @click="remove(index)">删除</el-button></div>
    </div>
    <el-button :loading="busy" :disabled="busy || modelValue.length>=5" @click="choose(null)">导入图片</el-button>
    <span class="image-help" role="status">{{ busy?'正在导入并校验图片…':'PNG / JPG，单张≤5MB，每处最多5张；点击图片预览。' }}</span>
    <div v-if="error" class="image-error" role="alert">{{ error }} <el-button link type="primary" @click="choose(replaceIndex)">重新选择</el-button><el-button link @click="cancelError">取消本次导入</el-button></div>
  </div>
</template>
<script setup>
import { ElButton } from 'element-plus'
import { ref,onBeforeUnmount,getCurrentInstance } from 'vue'
import { uploadQuestionImage } from '../api'
import QuestionImages from './QuestionImages.vue'
const props=defineProps({modelValue:{type:Array,default:()=>[]},context:{type:Object,default:()=>({})},label:{type:String,default:'选择题目图片'}})
const emit=defineEmits(['update:modelValue','state'])
const input=ref(),busy=ref(false),error=ref(''),key=getCurrentInstance().uid
let replaceIndex=null,disposed=false,controller
function state(){emit('state',{key,busy:busy.value,error:!!error.value})}
function choose(index){replaceIndex=index;input.value.value='';input.value.click()}
function cancelError(){error.value='';state()}
function remove(index){const next=[...props.modelValue];next.splice(index,1);emit('update:modelValue',next)}
async function upload(event){
  const file=event.target.files?.[0];if(!file || busy.value)return
  error.value=''
  if(!((file.type==='image/png'&&/\.png$/i.test(file.name))||(file.type==='image/jpeg'&&/\.jpe?g$/i.test(file.name))))error.value='只支持PNG、JPG/JPEG图片'
  else if(!file.size || file.size>5*1024*1024)error.value='图片须非空且不超过5MB'
  if(error.value){state();return}
  busy.value=true;state();controller=new AbortController()
  try{
    const {data}=await uploadQuestionImage(file,controller.signal)
    if(disposed)return
    if(data.status!=='READY'||!data.id)throw Error('图片导入未完成，请重试')
    const next=[...props.modelValue];if(replaceIndex==null)next.push(data.id);else next.splice(replaceIndex,1,data.id)
    emit('update:modelValue',next)
  }catch(e){if(!disposed)error.value=e.response?.data?.message||e.message||'导入失败，原图片已保留'}
  finally{if(!disposed){busy.value=false;state()}}
}
onBeforeUnmount(()=>{disposed=true;controller?.abort();emit('state',{key,busy:false,error:false})})
</script>
<style scoped>
.image-editor { width:100%; margin-top:8px; }
.file-input { position:absolute; width:1px; height:1px; opacity:0; pointer-events:none; }
.image-item { display:inline-block; margin:0 12px 8px 0; vertical-align:top; }
.image-help { color:var(--muted);font-size:12px;margin-left:8px; }
.image-error { color:#dc2626;font-size:13px;margin-top:6px; }
</style>
