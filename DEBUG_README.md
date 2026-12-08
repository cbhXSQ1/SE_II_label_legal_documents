# 前端冒烟测试与 Bug 修复记录（`debug/mote-ink`）

- **测试基线**：`main` 分支 `351de56`（`feat: 任务流程模板与任务级最终确认`）
- **测试范围**：在前端 Mock 模式（`http://localhost:5173`，`VITE_USE_MOCK=true`）下覆盖 `liu`（标注员）、`wang`（仲裁员）、`qian`（任务管理者）、`zhangsan`（学生/标注员）、`zhao`（教师）、`sun`（领域专家）、`admin`（管理员/教学管理）全部 7 个账号的核心流程与权限拦截。

---

## 一、已定位并修复的 Bug

### Bug 1：任务管理者 `/export` 导出 ZIP 损坏 / 下载内容为 `text/html`

- **复现路径**：`qian`（任务管理者）登录 → 左侧菜单「导出」（`/export`）→ 点击任务 `T3` 的「导出」→ 弹窗中点击「导出」。
- **现象**：页面提示「导出成功：T3_标注导出.zip」，但浏览器实际下载的 `.zip` 文件无法解压（提示压缩包损坏或内容为空白）。
- **根因**：
  - `frontend/src/mock/handlers.js` 中 `exportCreate` 返回了不存在的静态路径 `downloadUrl: '/mock/' + fileName + '.zip'`；
  - Vite 开发服务器在 SPA 模式下对不存在路径回落返回 `index.html`（`Content-Type: text/html`），导致浏览器把 HTML 源码存成了 `.zip`；
  - 同时 Mock 端未根据导出弹窗勾选的 `content`（`标注数据` / `论证图示` / `两者`）和 `dataFormat`（`Excel` / `JSON` / `两者`）动态生成真实文件内容。
- **修复方案**：
  1. 新增 `frontend/src/mock/zipBuilder.js`：纯 JS 实现标准 PKZIP（Stored + UTF-8 文件名标志 + CRC32 校验）打包，不引入额外依赖；
  2. 修改 `frontend/src/mock/handlers.js` 的 `exportCreate`：按用户勾选的中文选项精准生成文件并打包为 `application/zip` Blob，返回 `URL.createObjectURL(blob)`。
- **实测验证**（在 `http://localhost:5173/export` 逐项点击触发浏览器下载，并用 Python `zipfile.ZipFile.testzip()` 校验）：

| 勾选组合 | 实际下载体积 | 压缩包内文件 | `testzip()` 校验 |
| --- | :---: | --- | :---: |
| 标注数据 + Excel | 1,283 B | `manifest.json`、`annotation.csv`（含 UTF-8 BOM） | 通过（`None`） |
| 标注数据 + JSON | 3,802 B | `manifest.json`、`annotation.json` | 通过（`None`） |
| 标注数据 + 两者 | 4,756 B | `manifest.json`、`annotation.json`、`annotation.csv` | 通过（`None`） |
| 论证图示 | 1,018 B | `manifest.json`、`diagram.svg` | 通过（`None`） |
| 两者 + 两者 | 5,437 B | `manifest.json`、`annotation.json`、`annotation.csv`、`diagram.svg` | 通过（`None`） |

---

### Bug 2：在首页 `/` 点击「退出登录」闪现空白首页

- **复现路径**：任意账号登录停留在首页 `/` → 点击右上角头像下拉菜单「退出登录」。
- **现象**：跳回 `/login` 前会短暂闪现空白首页（「，你好」「当前身份：」「暂无可用功能入口」）。
- **根因**：`frontend/src/layouts/AppLayout.vue` 的 `onLogout()` 先执行 `await auth.logout()` 清空 Pinia 中的 `auth` 状态，触发当前首页重渲染为空白，之后才执行 `router.push('/login')`。
- **修复方案**：修改 `frontend/src/layouts/AppLayout.vue` 的 `onLogout()`，调整为先 `await router.replace('/login')` 离开受保护布局，再 `await auth.logout()` 清理会话。
- **实测验证**：在首页 `/` 点击「退出登录」，直接跳转 `/login`，不再闪现空白首页，控制台 0 报错。

---

### 补充修复（合并前 review）：导出数据按任务文书取 + 图示格式真实生效

1. **导出内容固定取 D1**：`exportCreate` 原先把 `ctx.db.D1` 当作全部任务的数据源，导出 T2/T3 时包内仍是 D1 的段落。现按 `task.documentId` 调用 `ctx.db.docSegmentsOf(...)` 生成标注数据（T3 → D6，T2 → D4），并在 `manifest.json` 与 `annotation.json` 中写入 `documentId`。
2. **图示格式未生效**：原来无论勾选 PNG / JPG / SVG 都输出 `diagram.svg`。现在 SVG 直接输出；PNG / JPG 通过浏览器 canvas 转换后输出 `diagram.png` / `diagram.jpg`；转换失败时回退 SVG，并在 manifest 中写入 `diagramFormatFallback` 说明实际格式。

验证：Mock 模式下直接调用导出处理器并解包校验——T3 的 `documentId` 为 `D6`、首段为「出租人应当按照约定将租赁物交付承租人」；PNG 文件头 `89 50 4e 47`，JPG 文件头 `ff d8 ff e0`，SVG 文件头 `3c 73 76 67`；`zipfile.testzip()` 均为 `None`。UI 端 `qian` 登录后导出 T3 成功提示正常、控制台 0 报错。

---

## 二、测试中发现的其余待优化项（仅记录，未改动原有业务主逻辑）

1. **仲裁页 `/arbiter/decide`「原文」列显示冲突描述（Mock 数据）**：在 `T2/D4` 裁定弹窗与区间对照表中，`原文` 列目前展示的是冲突描述文本（如 `P4 的要素类型不一致`），而非裁判文书对应区间的原文片段。
2. **窄屏响应式细节（`< 980px` 视口）**：
   - `/task/documents` 的「文书详情」弹窗在较窄窗口下略宽；
   - 部分数据表格右侧操作列在窄屏下需横向滚动；
   - `/task/list`「新建任务」弹窗中「需要仲裁」开关与右侧提示文字间距偏紧。

---

## 三、回归验证记录

- `npm --prefix frontend run build`：生产构建通过，0 错误；
- 浏览器全流程冒烟（`liu` / `wang` / `qian` / `zhangsan` / `zhao` / `sun` / `admin`）：控制台 0 JS 报错、0 失败请求；
- 导出 ZIP 5 种组合与首页退出登录均已端到端实测通过。
