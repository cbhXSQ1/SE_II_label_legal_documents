# GUI 页面测试问题截图留证（2026-12-15）

- 测试环境：真实前端 `http://127.0.0.1:5173` + 真实后端 `http://127.0.0.1:18082` + MySQL `legal_test`
- 浏览器：Edge / Playwright，主视口 1440×900
- 完整记录见：[GUI页面测试记录-2026-12-15.md](../GUI页面测试记录-2026-12-15.md)

## 1. `/apply` 显示后端原始 JSON

未登录访问 `/apply` 时被 Vite 的 `/app` 代理前缀误拦截，页面显示 `接口不存在` 原始 JSON。

![apply raw json](01-apply-raw-json.png)

## 2. 文书详情显示内部账号 ID 与原始时间戳

文书详情弹窗底部显示“填写人 u8”“填写时间 2026-12-15T07:30:31.668815”。

![document detail raw id timestamp](02-document-detail-raw-id-timestamp.png)

## 3. 教师未选班级时自动出现红色错误

进入 `/teacher/class-learning` 和 `/teacher/targeted` 立即显示“数据加载失败 / 请选择班级”。

![teacher class learning error](03-teacher-class-learning-error.png)

![teacher targeted error](04-teacher-targeted-error.png)

## 4. 学生未加入班级时显示“加载失败”

学生首页显示“加载失败 重试”，材料页与练习页显示红色“数据加载失败 / 学生尚未加入班级”。

![student home load failed](05-student-home-load-failed.png)

![student materials not in class](06-student-materials-not-in-class.png)

![student exercises not in class](07-student-exercises-not-in-class.png)

## 5. 仲裁员进入比对与裁定页立即弹出红色错误

进入页面即弹出“本轮没有可用提交”，图示区和区间表均为空态。

![arbiter decide default error toast](08-arbiter-decide-default-error-toast.png)

## 6. AI 供应商 / AI 对话记录表格操作列重叠

固定操作列覆盖前一列，AI 供应商页表头挤成“状态操作”；AI 对话记录页“更新时间”列与操作列重叠。

![ai providers header overlap](09-ai-providers-header-overlap.png)

![ai conversations header overlap](10-ai-conversations-header-overlap.png)

## 7. 任务进度状态标签被省略号截断

“切分已确认”标签超出状态列宽度，显示为截断文本。

![task progress status truncated](11-task-progress-status-truncated.png)

## 8. 表格列宽不足导致断行

标注指南页“关系 5”被拆字断行；教师练习任务页“题目数”表头断成“题目 / 数”。

![admin guide tag count wrap](12-admin-guide-tag-count-wrap.png)

![teacher exercises header wrap](13-teacher-exercises-header-wrap.png)

## 9. 1024 宽度下任务列表操作列被裁切

任务列表右侧“更多”操作被裁切在视口外，需要横向滚动才能看到。

![narrow task list clipped](14-narrow-1024-task-list-clipped.png)

## 10. 身份选择页卡片偏左、右侧大面积留白

两个身份卡片只占页面左侧约三分之一。

![select page unbalanced](15-select-page-unbalanced.png)
