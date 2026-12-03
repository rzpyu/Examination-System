import { createApp } from 'vue'
import { createPinia } from 'pinia'
import { ElLoading } from 'element-plus'
import 'element-plus/dist/index.css'
import App from './App.vue'
import router from './router'
import './styles.css'

const app = createApp(App)
app.use(createPinia())
app.use(router)
app.directive('loading', ElLoading.directive)
// Vue observes rejected event-handler promises. Expected API failures were already shown.
app.config.errorHandler=(error)=>{if(!error?.handled && error!=='cancel' && error!=='close')console.error(error)}
app.mount('#app')
