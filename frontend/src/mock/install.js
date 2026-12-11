// 组合根：Mock 模式的传输层装配。
// 仅在 vite 的 mock 入口（dev:mock / build:mock）通过别名 '@transport-install'
// 引入；真实构建不会包含本文件及其依赖。
import request from '@/api/request'
import { createMockAdapter } from '@/mock/adapter'
import { getDb } from '@/mock/db'

export function installMockTransport() {
  // 用一个自定义 adapter 拦截请求，返回统一 AppResult
  request.defaults.adapter = createMockAdapter(getDb())
}

export const installTransport = installMockTransport
