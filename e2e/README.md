# 真实全流程 E2E（交付验收）

本目录的 E2E **只连真实后端 + 干净 MySQL**，不使用 Mock，也不使用 `legal_test` 里的任务/文书演示数据。

## 流程覆盖

`clean-full-flow.mjs` 会自动完成：

1. 6 个账号通过真实“申请 → 审批”创建：任务管理者、2 名标注员、仲裁员、教师、学生
2. 管理员上传并解析真实 v1.2 指南 docx，导入指南版本
3. 任务管理者上传文书、创建并发布 FULL + 仲裁任务
4. 2 名标注员提交切分，产生真实区间冲突
5. 仲裁员逐条裁定、生成统一切分
6. 标注员提交结构化标注、生成持久化图示
7. 仲裁员图示审查通过
8. final-readiness 通过 → 任务级最终确认 → `CONFIRMED`
9. 核对最终版本、导出列表

每次运行使用唯一 `RUN_ID`，可在同一个干净库连续执行多次。

## 运行

### 1. 建干净库

```powershell
# 在项目根目录执行（通过环境变量或 -DbPassword 传入本机 MySQL 密码）
$env:LEGAL_DB_PASSWORD='<你的本机MySQL密码>'
powershell -ExecutionPolicy Bypass -File .\e2e\setup-clean-db.ps1
```

会创建 `legal_e2e`，按 V001–V016 应用迁移，只复制一个 ADMIN 引导账号（不复制任何任务/文书/指南/班级业务数据）。

### 2. 在 18082 启动真实后端连接干净库

```powershell
$env:SERVER_PORT='18082'
$env:LEGAL_JDBC_URL='jdbc:mysql://127.0.0.1:3306/legal_e2e?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:LEGAL_DB_USER='root'
$env:LEGAL_DB_PASSWORD='<你的本机MySQL密码>'
java -jar backend\legal-app\target\legal-app-0.1.0-SNAPSHOT.jar
```

### 3. 跑 E2E

```powershell
$env:E2E_BASE='http://127.0.0.1:18082'
node e2e\clean-full-flow.mjs
```

成功时输出 `E2E_RESULT=PASS (55 checks)` 和任务 ID。

## 与 Mock 的边界

- `frontend/src/mock/**`、`npm run test:run`：只用于**单元/分支测试和离线调试**。
- 本目录 E2E：交付验收唯一依据，必须真实后端 + 干净库 + 自己创建的数据。
- 不允许用 Mock 结果或预置演示任务证明功能完成。

## 当前未覆盖

- 前端页面点击级交互（本 E2E 走 HTTP API）
- 教师/学生的班级、练习、作答、反馈教学业务
- 领域专家提问/回复、退回重开、多文书任务
