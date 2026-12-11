import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import 'element-plus/dist/index.css'
import * as Icons from '@element-plus/icons-vue'
import App from './App.vue'
import router from './router'
import { installTransport } from '@transport-install'
import './styles/index.css'

// 先装配传输层（真实后端为空实现，Mock 模式安装内置 adapter），再创建应用
installTransport()

// 多标签页共享 localStorage：其他标签页切换账号/退出后，本页立即刷新，避免界面身份与请求凭证错位。
window.addEventListener('storage', (event) => {
  if (event.key === 'seii.session') {
    location.reload()
  }
})

const app = createApp(App)
app.use(createPinia())
app.use(router)
app.use(ElementPlus, { locale: zhCn })
// 全量注册图标，页面里可直接 <el-icon><Menu /></el-icon>
for (const [name, comp] of Object.entries(Icons)) {
  app.component(name, comp)
}
app.mount('#app')
