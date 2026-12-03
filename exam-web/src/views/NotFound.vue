<template><main class="not-found"><h1>页面不存在</h1><p>请检查访问地址，或返回平台首页继续操作。</p><router-link to="/">返回首页</router-link><button type="button" @click="$router.back()">返回上一页</button></main></template>
<style scoped>.not-found{max-width:700px;margin:15vh auto;padding:32px;text-align:center}.not-found a,.not-found button{margin:12px;display:inline-block}</style>
