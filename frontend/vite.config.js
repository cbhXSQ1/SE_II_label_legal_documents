import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

// Mock 是启动/构建入口的选择，业务代码不感知：
// - npm run dev / npm run build：'@transport-install' -> 真实传输层（空实现）
// - npm run dev:mock / npm run build:mock：'@transport-install' -> Mock 装配
// 真实构建不会引入 src/mock 下的任何模块。
export default defineConfig(({ mode }) => {
  const useMock = mode === 'mock'

  return {
    plugins: [vue()],
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url)),
        '@transport-install': fileURLToPath(
          new URL(useMock ? './src/mock/install.js' : './src/bootstrap/transport.js', import.meta.url)
        )
      }
    },
    server: {
      port: 5173,
      proxy: {
        // 只代理 /app/ 下的后端接口，避免 /apply 等前端路由被误转发到后端
        '^/app/': {
          target: 'http://localhost:8080',
          changeOrigin: true
        }
      }
    },
    build: {
      rollupOptions: {
        output: {
          manualChunks(id) {
            const path = id.replace(/\\/g, '/')
            if (path.includes('/src/mock/')) return 'mock'
            if (!path.includes('/node_modules/')) return
            if (/\/node_modules\/(vue|vue-router|pinia|axios|@vue)\//.test(path)) return 'vue-vendor'
            if (path.includes('/node_modules/element-plus/') || path.includes('/node_modules/@element-plus/')) return 'element-plus'
          }
        }
      }
    }
  }
})
