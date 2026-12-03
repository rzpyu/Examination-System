<template>
  <div class="candidate-identity" aria-label="考生信息">
    <span>姓名：<strong>{{ name || '未填写' }}</strong></span>
    <span>学号：<strong>{{ studentNo || '未填写' }}</strong></span>
    <span>手机号：<strong>{{ phone || '未填写' }}</strong></span>
    <span>班级：<strong>{{ className || '未分班' }}</strong></span>
  </div>
</template>
<script setup>
defineProps({ name: String, studentNo: String, phone: String, className: String })
</script>
<style scoped>
.candidate-identity { display:flex; flex-wrap:wrap; gap:12px 28px; padding:16px 20px; margin-bottom:16px; background:#fff; border:1px solid #e2e8f0; border-radius:8px; color:#475569; font-size:14px; }
strong { color:#17234c; font-weight:600; }
@media print { .candidate-identity { color:#000; border-color:#999; } }
</style>
