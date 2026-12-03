<template>
  <div v-if="ids?.length" class="question-images">
    <div v-for="id in ids" :key="id" class="question-image">
      <el-image v-if="images[id]?.url" :src="images[id].url" :preview-src-list="[images[id].url]" preview-teleported fit="contain" alt="题目附图，点击预览" />
      <span v-else-if="images[id]?.error" role="alert">图片加载失败 <el-button link @click="reload">重新加载</el-button></span>
      <span v-else role="status">图片加载中…</span>
    </div>
  </div>
</template>
<script setup>
import { ElButton, ElImage } from 'element-plus'
import { ref, watch, onBeforeUnmount } from 'vue'
import http from '../api/http'
const props=defineProps({ids:{type:Array,default:()=>[]},context:{type:Object,default:()=>({})}})
const images=ref({});let epoch=0,controller
function clear(){controller?.abort();for(const value of Object.values(images.value))if(value.url)URL.revokeObjectURL(value.url);images.value={}}
async function reload(){
  const current=++epoch;clear();controller=new AbortController()
  await Promise.all(props.ids.map(async id=>{
    const c=props.context
    const url=c.student?`/api/student/records/${c.recordId}/media/${id}`:`/api/question-media/${id}`
    try{const r=await http.get(url,{params:c.student?{}:{questionId:c.questionId,recordId:c.recordId},responseType:'blob',silent:true,signal:controller.signal});if(current===epoch){if(!r.data?.type?.startsWith('image/'))throw Error('invalid image');images.value[id]={url:URL.createObjectURL(r.data)}}}
    catch{if(current===epoch)images.value[id]={error:true}}
  }))
}
watch(()=>JSON.stringify([props.ids,props.context]),reload,{immediate:true})
onBeforeUnmount(()=>{epoch++;clear()})
</script>
<style scoped>
.question-images { display:flex; flex-wrap:wrap; gap:8px; margin:8px 0; max-width:100%; }
.question-image { max-width:100%; }
.question-image .el-image { width:220px; height:150px; max-width:100%; border:1px solid var(--line); border-radius:6px; background:#fff; }
</style>
