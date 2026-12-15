# 公共资料：资料阅读与疑难问题文档

## 1. 定位

- **资料阅读**：只读展示系统内全部已导入指南版本及完整内容（要素、关系、图示规则），所有身份均可阅读。
- **疑难问题文档**：记录按指南处理分歧时遇到的问题与解决办法，作为全局知识库供所有身份阅读；管理员维护。

侧边栏在每种身份的导航末尾统一追加两个入口：`资料阅读`（`/library/guides`）与 `疑难问题文档`（`/library/faqs`）。

## 2. 指南文档阅读

指南不再只以“要素/关系/图示规则”四页的形式展示：系统保存指南原文，并提供完整文档的网页预览，不假设未来指南的章节结构。

### 2.1 存储模型

迁移 V025 新增 `guide_document`：

| 字段 | 类型 | 说明 |
|---|---|---|
| `version` | VARCHAR(128) PK | 关联 `guide_version(version)`，随版本级联删除 |
| `file_name` | VARCHAR(255) NULL | 原始文件名 |
| `format` | VARCHAR(32) NULL | 原件格式（docx/html/md/txt/pdf 等） |
| `html_content` | LONGTEXT NULL | 服务端转换后的完整文档 HTML（网页预览缓存） |
| `updated_at` | DATETIME(6) NOT NULL | 生成/更新时间 |

原始文件仍保存在 `stored_file`，由 `guide_version.file_id` 指向；V025 同时为旧 v1.2 补齐已存在原件的 `file_id`。导入新指南时同步生成并保存 `html_content`；历史版本首次访问时自动从原件转换并缓存。

### 2.2 网页预览与格式兼容

- DOCX：按文档顺序解析标题层级、段落、表格、图片（内嵌为 data URL）与加粗/斜体/下划线/上下标，转成安全 HTML；
- HTML：清洗脚本与事件属性后直接预览；
- TXT / Markdown：转成段落与标题；
- PDF / 图片：前端按原始文件流内嵌预览；
- 其他暂不支持转换的格式：保留原件并降级为下载。

### 2.3 接口

- `GET /app/guide/list`：全部指南版本（版本号、适用范围、导入时间）
- `GET /app/guide/{version}`：结构化内容与 `diagramRules`（供标注、裁定、练习使用）
- `GET /app/guide/{version}/thumbnail`：卡片缩略预览 `{ version, fileName, format, html, hasFile, hasHtml }`（文档开头一小段安全 HTML，去掉图片 base64）
- `GET /app/guide/{version}/document`：完整文档预览 `{ version, fileName, format, html, hasFile }`
- `GET /app/guide/{version}/document/file`：下载/预览原始文件（任意已登录身份）

资料阅读页进入时以卡片网格铺开全部指南版本，每张卡片显示文档首页缩略预览（标题、摘要等真实内容按比例缩小；无法转换的格式显示文件类型封面）；点击卡片进入完整文档预览（默认“指南全文”页），并保留“非命题要素 / 命题要素 / 关系 / 图示规则”速查页；支持返回资料列表和 `?version=` 深链。标注、专家、学生、管理员的指南弹窗也增加“完整指南”页。任务、练习、题目仍按自身绑定的 `guideVersion` 读取指南。专家处理专家问题时，通过 `GET /app/annotation/guide?taskId=...` 自动获取该任务绑定的指南版本与图示规则（`EXPERT` 已加入只读角色），页面内提供“查看本任务指南”入口。

## 3. 疑难问题文档数据模型

迁移：`backend/legal-data-mysql/src/main/resources/db/mysql/V024__reference_faq_documents.sql`

表 `guide_faq_document`：

| 字段 | 类型 | 说明 |
|---|---|---|
| `faq_id` | VARCHAR(64) PK | 文档编号 |
| `title` | VARCHAR(255) NOT NULL | 标题 |
| `guide_version` | VARCHAR(128) NULL | 可选关联的指南版本，外键指向 `guide_version(version)` |
| `problem` | LONGTEXT NOT NULL | 遇到的问题 / 分歧描述 |
| `resolution` | LONGTEXT NOT NULL | 处理办法 / 结论（依据指南） |
| `tags` | JSON NULL | 标签数组，便于检索 |
| `status` | VARCHAR(32) NOT NULL | `PUBLISHED`（已发布）或 `DRAFT`（草稿），默认已发布 |
| `author_id` | VARCHAR(64) NULL | 创建人账号 |
| `updated_by` | VARCHAR(64) NULL | 最近更新人账号 |
| `created_at` / `updated_at` | DATETIME(6) NOT NULL | 创建 / 更新时间 |

索引：`idx_faq_status_updated(status, updated_at)`、`idx_faq_guide(guide_version)`。删除指南版本时，引用计数同时统计 `guide_faq_document`，被文档引用的版本不可删除。

## 4. 接口与权限

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/app/reference/faqs` | 任意已登录身份 | 分页查询，支持 `keyword`（标题/问题/办法/标签）与 `guideVersion`；普通身份只返回已发布，管理员可看草稿 |
| GET | `/app/reference/faqs/{faqId}` | 任意已登录身份 | 文档详情；草稿仅管理员可见 |
| POST | `/app/reference/admin/faqs` | ADMIN | 新建文档；校验标题/问题/处理办法非空、指南版本存在、状态合法 |
| PUT | `/app/reference/admin/faqs/{faqId}` | ADMIN | 更新文档，保留原创建人/创建时间 |
| DELETE | `/app/reference/admin/faqs/{faqId}` | ADMIN | 删除文档 |

所有接口返回统一 `AppResult`；列表返回 `PageResult<GuideFaqView>`，作者/更新人姓名通过 `AccountRepository.findByIds` 批量解析。
