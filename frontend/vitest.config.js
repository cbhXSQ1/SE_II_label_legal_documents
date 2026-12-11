import { defineConfig } from 'vitest/config'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

// 单测默认走真实传输层（空实现），页面/请求层不感知 Mock。
// Mock 相关单测直接 import '@/mock/handlers'，不依赖入口别名。
export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
      '@transport-install': fileURLToPath(new URL('./src/bootstrap/transport.js', import.meta.url))
    }
  },
  test: {
    environment: 'jsdom',
    globals: true,
    include: ['src/__tests__/**/*.test.js']
  }
})
