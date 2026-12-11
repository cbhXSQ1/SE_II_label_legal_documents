# 法律论证标注与教学支持系统 · 前端

Vue 3 前端，只连接真实后端（Spring Boot / MySQL）。项目内不包含 Mock 数据层，也没有演示种子数据；所有验收都应在真实环境中走完整业务流程。

## 技术栈

- Vue 3（组合式 API `<script setup>`）+ Vite
- Vue Router 4（路由 + 守卫）、Pinia 2（状态）、Axios（请求）
- Element Plus（UI 组件）

## 目录结构

```
src/
├─ api/          request.js 统一解包 AppResult；index.js 按模块组织接口
├─ store/        auth.js 当前账号/身份会话
├─ router/       路由定义 + 登录/身份守卫
├─ layouts/      布局
├─ views/        页面（login/select/home/annotate/admin/teacher/student/…）
├─ components/   复用组件
├─ composables/  useLoadState 等加载/错误态
└─ utils/        领域字典、导航、格式化、presenter
```

## 运行

```bash
cd frontend
npm install
npm run dev          # http://localhost:5173，/app 代理到 http://localhost:8080
```

账号必须由系统真实流程创建：管理员/教学管理员审批账号申请，或教学管理员导入班级名单。仓库不提供演示账号。

## 与后端契约

- 统一响应 `{ success, message, data, allowedActions }`，`api/request.js` 已解包，`success=false` 时自动提示并 reject。
- 请求头带 `Authorization`（登录凭证）。
- 分页 `{ records, total, page, size }`；`size` 上限 100。

## 测试

```bash
npm run test:run     # Vitest 单元测试（presenter、加载态、表单规则）
npm run build        # 生产构建
```

完整业务验收使用真实 E2E：在干净数据库上通过真实接口完成“申请/审批建号 → 上传文书 → 创建任务 → 切分/裁定 → 结构化 → 图示审查 → 最终确认 → 教师/学生教学流程”。不使用 Mock 或预置演示数据作为验收依据。
