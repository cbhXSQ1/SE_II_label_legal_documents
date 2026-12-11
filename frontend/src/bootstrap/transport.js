// 组合根：真实后端的传输层装配。
// 真实模式不替换 axios adapter，请求由 /app 代理转发到 Spring Boot。
// Mock 模式通过 vite 别名把 '@transport-install' 指向 '@/mock/install'，
// 业务代码只依赖 installTransport() 这个入口，不感知当前是 Mock 还是真实后端。
export function installTransport() {}
