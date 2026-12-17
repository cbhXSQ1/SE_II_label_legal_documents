# 登录界面美化与交互升级说明（`debug/moteink`）

- **基线提交**：`main`（`1ae3642`）
- **目标分支**：`debug/moteink`
- **适用范围**：中文裁判文书法律论证结构标注与教学支持系统前端登录页与文书上传表单体验优化（不改动后端接口字段与业务契约）

---

## 一、核心改动清单

| 文件 | 变更内容 |
| --- | --- |
| `frontend/src/views/login/LoginView.vue` | 封面氛围升级、横向双栏磨砂登录卡片、登录历史记录下拉框与记住密码、温润宣纸居中弹窗 |
| `frontend/src/utils/loginHistory.js` | 新增本地登录历史存储模块（按最近登录排序，上限 12 条，支持单条删除、清空与损坏容错） |
| `frontend/src/__tests__/loginHistory.test.js` | 新增 `loginHistory` 模块 4 项单元测试 |
| `frontend/src/utils/uploadRules.js` | 新增共用函数 `deriveDocumentTitleFromFileName`，统一从上传文件名推导默认标题 |
| `frontend/src/views/teacher/TeacherDocumentsView.vue` | 补齐文书标题必填拦截，并支持选文件自动预填标题与移除自动清理 |
| `frontend/src/views/task/DocumentListView.vue` | 接入选文件自动预填标题与移除自动清理，与教学端保持一致 |
| `frontend/src/__tests__/uploadRules.test.js` | 新增 `uploadRules` 模块 2 项单元测试（标题推导与文件格式/空内容校验） |

### 1. 第一屏封面（克制微光版）
- 新增低幅呼吸感的法律论证图谱舞台（`P1~P4` 命题节点与适度加深的 `S` / `A` 关系标签、沿线微光光点、低幅度鼠标视差）。
- 叠加低饱和 5 色微光动态粒子（Canvas 底层渲染，距离节流且不遮挡文字与按钮）。
- 移除底部文字栏与右上角状态胶囊，增加四步流程胶囊，并放大提亮无胶囊的「查询申请结果 →」入口。

### 2. 横向双栏登录卡片（低调低奢四层明度）
- 拉开 **深黑檀背景 → 深胡桃黑檀左栏 → 暖炭磨砂右栏 → 内凹黑曜石输入框** 的四层明度阶梯，外框辅以香槟古铜细描边与分割线。
- **左栏**：保留副文，中区每次打开登录面板随机切换经典法律名言（点击名言本身可换句，已去除多余提示字），底部明显展示「切分 · 标注 · 关系 · 裁定」。
- **右栏**：内置「历史登录记录」暗色下拉框、明暗文密码切换、勾选「记住密码（下次选中自动填入）」与无下划线提亮的「清空记录」按钮；底部提供同级别辨识度的「还没有账号？去申请」和「查询申请结果 →」。

### 3. 本地登录记录与安全边界
- 仅在**勾选「记住密码」并登录成功**后，随记录保存密码；未勾选时仅记录账号、姓名与身份备注，并清除该账号既往缓存密码。
- 选中「已记密码」记录时自动填充账号与密码；选中「仅账号」记录时仅填充账号并清空密码、自动聚焦密码框。

### 4. 温润宣纸居中弹窗
- 为「申请账号」「申请已提交」「查询申请结果」三个 `<el-dialog>` 启用 `align-center` 垂直水平居中。
- 统一切换为低刺眼度的「温润宣纸」底板（`#f2ede2`）+ 高清晰浅象牙输入面（`#fbf8f1`）+ 深胡桃棕主按钮（`#6c4630`），消除黑底弹出纯白弹窗的强对比不适感，同时保证填表清晰易辨。

### 5. 教学端 & 任务端文书上传：标题自动预填与必填拦截
- **标题非空拦截对齐**：为 `TeacherDocumentsView.vue` 补齐与 `DocumentListView.vue` 一致的标题必填校验（`trim()` 为空时提示「请填写文书标题」），避免离线 Mock 下生成「未命名文书」。
- **选文件自动预填标题**：提取共用方法 `deriveDocumentTitleFromFileName`，在两个页面选择合法文书文件后自动剥离路径与后缀预填进标题框；若用户已手工修改标题，则换文件不会覆盖用户手写内容；移除未改动的预填文件时同步恢复清空。

---

## 二、测试与验证结果

### 1. 全量前端单元测试与接口契约测试
执行命令：
```powershell
npm --prefix frontend run test:run
```
- **结果**：**13 个测试文件、112/112 用例全部通过**（`0` 失败，`0` 跳过）。
- 重点覆盖：
  - `src/__tests__/mockContract.test.js`（21 项）：申请查询脱敏与审批账号、角色人员列表权限、任务生命周期读模型、专家问题上下文与状态、指南解析校验、教学读模型与学习统计、文件鉴权与分页上限。
  - `src/__tests__/mock.test.js`（11 项）：Mock 鉴权、申请查询按编号/账号、教师班级、非本人任务隔离、引用文书隐藏、图示审查与调整、普通标注任务单文书限制。
  - `src/__tests__/loginHistory.test.js`（4 项）：空/损坏数据容错、勾选/取消记住密码状态更新、去重排序与 12 条上限截断、单条删除与清空。
  - `src/__tests__/uploadRules.test.js`（2 项）：中英文/多点号/路径文件名标题推导，以及文书扩展名白名单与空文件校验。
  - `src/__tests__/taskPresentation.test.js`（19 项）、`src/__tests__/aiStore.test.js`（10 项）、`src/__tests__/ai.test.js`（9 项）、`src/__tests__/notification.test.js`（9 项）、`src/__tests__/useLoadState.test.js`（9 项）、`src/__tests__/teachingPresentation.test.js`（8 项）、`src/__tests__/workflow.test.js`（4 项）、`src/__tests__/nav.test.js`（3 项）、`src/__tests__/guiFixes.test.js`（3 项）。

### 2. 前端生产与 Mock 构建验证
- `npm --prefix frontend run build`：通过（`10.25s`）。
- `npm --prefix frontend run build:mock`：通过（`11.42s`）。

### 3. 真实浏览器端到端冒烟测试（Mock 原型 `http://localhost:5173/login`）
- **控制台与请求检查**：全程 `0` JS 报错、`0` 404/500 失败请求。
- **封面与弹窗**：封面图谱、粒子与按钮正常渲染；「申请账号」与「查询申请结果 →」弹窗居中打开/关闭正常，查询无效申请记录时正常给出中文业务提示。
- **双栏卡片与名言**：点击「登录」正常展开双栏卡片，左栏名言点击切换正常。
- **多账号登录、接口加载与历史记录闭环**：
  - `liu`（勾选记住密码）：跳转标注员工作台，`/annotate` 任务列表正常加载；退出重选 `liu` 自动回填账号与密码。
  - `qian`（未勾选记住密码）：跳转任务管理工作台，`/task/list` 正常加载；退出后下拉框显示「仅账号」，点选不填密码。
  - `wang`（裁定专家）：登录裁定工作台并正常加载裁定任务列表。
  - `admin`（总管理员）：多身份 `/select` 页选「总管理员」进入后台，`/admin/units` 与 `/admin/accounts` 均正常加载。
  - 单条删除 `×` 与「清空记录」按钮交互正常。
- **已知环境观察（非本次改版引入）**：Mock 模式下未预置单位目录，故「申请账号」单位下拉仅见「其他（申请创建新单位）」，`/admin/units` 列表为空；`969px` 窄屏下 `/annotate` 表格最右侧操作列需横向滚动。

---

## 三、本地运行方式

```powershell
# 启动 Mock 前端原型（默认 http://localhost:5173）
npm --prefix frontend run dev:mock

# 运行全量前端单元测试与接口契约测试
npm --prefix frontend run test:run
```
