# AI 标注建议采纳与修改口径定义

日期：2026-12-18  
状态：口径基线（后续实现与统计必须遵守本文件）  
适用范围：普通标注工作台（`AnnotateView`）中的 AI 辅助标注建议，包括切分、要素、关系、结构化/图示建议。  
不适用范围：AI 答疑对话、教师 AI 出题、学生 AI 点评等非标注建议场景。

## 1. 为什么要先定口径

分析中心需要展示“AI 标注建议”的使用效果，包括生成数量、采纳率、修改率、未采纳率等。如果“采纳”“修改”没有统一定义，不同实现很容易出现：

- 把“拖入人工栏”直接等同于“最终采纳”；
- 把修改理由文案算作修改标签；
- 把重新生成后被覆盖的旧建议继续计入分母；
- 在草稿或未提交轮次上计算采纳率；
- 同一个建议被重复拖入导致重复计数；
- 没有来源记录时把人工写的相同内容误算成 AI 采纳。

因此本文件明确对象、事件、核心字段、匹配规则、指标公式和落库模型。

## 2. 基本单位与术语

### 2.1 AI 建议批次（Batch）

一次 AI 生成调用（如“切分 AI 标注”“要素 AI 标注”“关系 AI 标注”“结构化 AI 标注”）成功返回的全部建议，记为一个批次 `batch_id`。失败、超时、格式校验不通过的调用不计入 AI 建议批次（仅可做诊断日志）。

同一 `(task_id, document_id, round_type, account_id, action)` 下可能多次生成：

- 只有**提交前最后一次生成**的有效批次进入“最终采纳/修改/未采纳”的分母；
- 之前的批次状态记为 `SUPERSEDED`（被新建议覆盖），不进入最终利用率分母，但保留用于统计“AI 调用次数/重新生成次数”；
- 未提交、草稿状态下的批次只计入“生成/草稿”统计，不进入最终采纳率分母。

### 2.2 AI 建议单元（Suggestion）

批次内的每一条建议称为一个建议单元，拥有稳定标识 `suggestion_id`，并计算不可变的 `core_key`（核心语义键）。不同标注环节的建议单元定义如下：

| 环节 action | 一个建议单元是什么 | 核心字段（参与 core_key 比较） | 非核心字段（不构成修改） |
|---|---|---|---|
| `CUTTING_ANNOTATE` | 一张 AI 切分卡片（对应原文一个区间 `[start,end)`） | 原文起止偏移 `start:end` | 卡片展示文案、换行/空白、拖拽顺序 |
| `ELEMENT_ANNOTATE` | 对一个段落/区间的一个要素建议 | 锚点（区间或稳定的段落锚点）+ 要素类型码（含基础类型与子类型，如 `SM`、`GM-L`） | 理由文字 `reason` 的润色/增删；展示顺序 |
| `RELATION_ANNOTATE` | 一条关系表达式，如 `S(P1,P2)` | 关系类型 + 成员编号顺序（见 2.3 规范化） | 空白、全半角、大小写、展示顺序 |
| `STRUCTURED_ANNOTATE` / 图示建议 | 一次生成的一份图示/结构化结构建议，作为 1 个建议单元 | 命题节点集合（节点 ID/类型）+ 规范化关系集合 + 边的起止与方向；**不包含节点坐标** | 节点坐标 `x/y`、缩放、布局、拖拽位置、显示折叠状态 |

批次生成时对完全相同的 `core_key` 去重，同一批次内重复建议只计 1 条。

### 2.3 关系规范化规则（关系 core_key）

以系统现有 `normalizeRelationCanonical` 的输出为准：

- 类型字母统一大写；
- 去除成员之间的空白，全角/半角分隔符统一为英文逗号；
- 成员按原顺序保留（当前版本中 `S(P1,P2)` 与 `S(P2,P1)` 是不同关系；`J/I` 在业务语义上虽为多命题组合，但 v1 口径仍以规范化输出的顺序作为 core_key，避免与现有表达式持久化格式不一致）。

后续若改变关系规范化语义（例如让 `J/I` 成员无序比较），必须升级 `core_key_version` 并在本文档记录变更。

## 3. AI 建议生命周期事件

建议单元从生成到提交归类，经历以下状态；所有事件均关联 `batch_id`、`suggestion_id`（批次级事件可为空）、任务/文书/轮次/标注员/环节。

| 事件/状态 | 触发时机 | 是否进入最终采纳率分母 | 说明 |
|---|---|---|---|
| `GENERATED` | AI 成功返回并写入 AI 标注栏 | 仅提交前的最终有效批次进入 | 记录 `item_count`、`provider_id`、`model`、`prompt_version`、`usage_json` |
| `SUPERSEDED` | 同范围同环节再次生成，旧批次被覆盖 | 否 | 旧批次保留用于统计重新生成次数 |
| `APPLIED`（应用） | 用户把某条 AI 建议拖入/点击应用（“写入”人工标注栏） | 否（中间行为） | 同一 `suggestion_id` 重复应用去重，只记第一次；**应用 ≠ 采纳** |
| `MODIFIED`（修改） | 已应用的建议在提交前被修改核心字段 | 最终由 `FINAL_MODIFIED` 计入 | 记录修改前后 `core_key` 摘要；修改理由/样式/位置不算 |
| `REJECTED`（显式拒绝） | 用户明确删除/忽略某条 AI 建议 | 最终归为未采纳 | 若界面没有单条拒绝入口，则只通过提交时的 `FINAL_DISCARDED` 判定 |
| `FINAL_ADOPTED`（最终采纳） | 最终提交中仍存在该建议，且核心字段未改变 | 是（分子） | 严格采纳；理由文字变化仍算最终采纳 |
| `FINAL_MODIFIED`（修改后采纳） | 最终提交中存在由该建议修改而来的项，核心字段已改变 | 是（分子） | 优先依据 `suggestion_id` 溯源；无溯源时使用第 5 节保守匹配规则 |
| `FINAL_DISCARDED`（未采纳） | 最终提交时未被使用，或应用后又被移除 | 是（分母中的其余部分） | 包含“应用后删除”“生成了但未应用”“重新生成被覆盖的旧批次之外”的情况 |

### 3.1 关键判定规则

1. **应用不等于采纳**：拖入人工栏后又删除，最终仍是 `FINAL_DISCARDED`。
2. **最终采纳看最终提交**：只有已提交轮次（`SUBMISSION` 状态为已提交/锁定）参与最终采纳率；草稿、进行中、已撤回轮次只展示“生成/草稿期应用”数量，不进入最终分母。
3. **先溯源，后语义匹配**：
   - 新数据优先通过 `suggestion_id` 贯穿“生成 → 应用 → 修改 → 提交结果”；
   - 旧数据或暂未带溯源的前端提交，允许按第 5 节语义匹配做保守推断，并在统计结果中标记 `source = DRAFT_DIFF`（区分于精确的 `EVENT`）。
4. **修改理由不算修改**：要素建议只改 `reason` 文字、关系建议只改空白/大小写、图示只拖拽坐标，都不算 `MODIFIED`。
5. **重新生成**：旧批次记 `SUPERSEDED`，不作为最终采纳率分母；新批次中若重新生成出相同 `core_key`，按新批次独立建议计算。
6. **人工补充不算未采纳**：最终提交里人工新增的项如果没有匹配任何 AI 建议，不影响 AI 建议的分母，只按该条 AI 建议本身是否匹配来归类。

## 4. 指标公式（面向教师/管理员展示）

所有百分比保留 1 位小数；分母为 0 时显示 `—`，不显示 `0%`，避免误导。界面上不出现 AUC、Precision@K 等开发指标。

设：

- `G` = 所有有效生成批次的建议总数（去重后，含被覆盖批次；仅用于“生成建议数/调用次数”）
- `A` = 提交轮次中最终有效批次的建议数（最终评估基数，`A = adopted + modified + discarded`）
- `adopted` = `FINAL_ADOPTED` 条数
- `modified` = `FINAL_MODIFIED` 条数
- `discarded` = `FINAL_DISCARDED` 条数

| 展示指标 | 公式 | 说明 |
|---|---|---|
| AI 生成建议数 | `G` | 含重新生成产生的建议；另可单独展示生成次数 |
| 待提交建议数 | 草稿批次的建议数 | 不计入最终比率 |
| 有效建议数 | `A` | 已提交轮次的最终有效批次建议数 |
| 严格采纳率 | `adopted / A` | 核心字段完全一致的最终采纳 |
| 修改后采纳率 | `modified / A` | 修改核心字段后仍被提交使用 |
| AI 建议利用率（总采纳率） | `(adopted + modified) / A` | 页面主指标，建议标注“含修改后采纳” |
| 未采纳率 | `discarded / A` | 应用后删除、未应用均计入 |
| 修改比例 | `modified / (adopted + modified)` | 已利用建议中需要人工修正的比例；分母为 0 显示 `—` |
| 交互应用率（可选，折叠/提示展示） | 去重 APPLIED 条数 / A | 仅说明“拖入过”的比例，不代表最终质量 |

示例：

| 场景 | 最终结果 | 展示指标 |
|---|---|---|
| 生成 3 条切分，应用 2 条且未改，提交 | 2 adopted, 0 modified, 1 discarded | 严格采纳率 66.7%，利用率 66.7%，未采纳率 33.3% |
| 生成 2 条要素，应用 1 条但改了类型，提交 | 0 adopted, 1 modified, 1 discarded | 严格采纳率 0%，修改后采纳率 50%，利用率 50%，修改比例 100% |
| 应用 1 条关系后提交前删除 | 0 adopted, 0 modified, 1 discarded | 交互应用率 100%，利用率 0% |
| 生成两次切分：第一次 5 条被覆盖，第二次 3 条提交时用 2 条 | 旧批次 SUPERSEDED；A=3；2 adopted | 生成建议数 8，有效建议数 3，严格采纳率 66.7% |
| 要素只把 `reason` 文案改短 | 仍为 FINAL_ADOPTED | 严格采纳率不变 |

## 5. 无溯源旧数据的保守匹配规则

在 `annotation_ai_event` 事件数据尚未覆盖的历史数据上，使用已保存的 `ai_workspace_draft`（最后一次 AI 草稿）与最终 `annotation_submission.content` 对比：

1. **最终采纳**：最终提交中存在与建议 `core_key` 完全相等的项。
2. **修改后采纳**（保守匹配，每个建议最多匹配一个最终项，一对一贪心）：
   - 切分：存在区间有交叠、但 `[start,end)` 不完全相同的最终切分；
   - 要素：存在同一锚点（同一段落/区间）但类型码不同的最终要素；
   - 关系：存在关系类型相同且共享至少一个成员，或共享相同成员集合但类型不同的最终关系；
   - 图示：存在共享同一批命题节点集合、但关系集合或边集合不同的最终图示。
3. **未采纳**：以上均未匹配。
4. **明确标注来源**：这类推断标记 `source = DRAFT_DIFF`；有完整事件记录时标记 `source = EVENT`，并在界面 tooltip 中说明“基于 AI 草稿与最终提交的语义比对/基于 AI 建议事件”。

> 语义匹配可能把“人工独立写出了相同内容”计为最终采纳，这是旧数据无溯源时的已知误差；新数据通过 `suggestion_id` 溯源消除该误差。

## 6. 落库模型（迁移 V030 计划）

为避免统计口径将来再次丢失，新增以下表（具体字段以迁移脚本为准，但语义不得弱化）：

### 6.1 `annotation_ai_batch`

| 字段 | 说明 |
|---|---|
| `batch_id` PK | 批次 ID |
| `task_id` / `document_id` / `round_id` / `round_type` | 归属范围 |
| `account_id` / `identity` | 触发 AI 的标注员会话 |
| `action` | `CUTTING_ANNOTATE` / `ELEMENT_ANNOTATE` / `RELATION_ANNOTATE` / `STRUCTURED_ANNOTATE` |
| `provider_id` / `model` / `prompt_version` | AI 来源 |
| `usage_json` | Token 用量等原始 usage |
| `item_count` | 本批次建议数 |
| `status` | `ACTIVE` / `SUPERSEDED` / `DRAFT` |
| `generated_at` | 生成时间 |

### 6.2 `annotation_ai_suggestion`

| 字段 | 说明 |
|---|---|
| `suggestion_id` PK | 建议单元 ID |
| `batch_id` FK | 所属批次 |
| `action` | 标注环节 |
| `ordinal` | 批次内序号 |
| `core_key` | 规范化核心语义键 |
| `core_key_version` | 口径版本，v1 = 1 |
| `content_json` | 建议原始内容（用于展示/回溯，不参与等值判断） |
| `final_outcome` | `PENDING` / `FINAL_ADOPTED` / `FINAL_MODIFIED` / `FINAL_DISCARDED` |
| `matched_submission_item` | 可选的最终提交对应项摘要 |
| `created_at` / `evaluated_at` | 时间 |

### 6.3 `annotation_ai_event`

| 字段 | 说明 |
|---|---|
| `event_id` PK | 事件 ID |
| `suggestion_id` / `batch_id` | 关联建议/批次 |
| `task_id` / `document_id` / `round_type` / `account_id` | 查询维度 |
| `action` | 标注环节 |
| `event_type` | `APPLIED` / `MODIFIED` / `REJECTED` / `SUPERSEDED`（批次级）等 |
| `before_key` / `after_key` | 修改前后核心键摘要 |
| `metadata_json` | 补充信息 |
| `created_at` | 事件时间 |

索引：`batch_id`、`suggestion_id`、`(task_id, document_id, created_at)`、`(account_id, created_at)`、`(action, event_type)`。

### 6.4 提交时评估

- 标注员提交轮次时，后端根据当前有效批次和最终提交内容计算每条建议的 `final_outcome`，写入 `annotation_ai_suggestion`，并生成对应的批次级统计缓存/查询数据；
- 若提交后又因“退回修改/重开轮次”重新提交，则对新一轮最终提交重新评估，旧评估保留历史或按最新有效提交覆盖（在实现中统一为“每个 round + submission 版本一条评估记录”，不得直接丢弃历史评估）。

## 7. 前端埋点契约（约定）

在普通标注工作台 AI 栏发生以下操作时上报结构化事件（或随草稿/提交请求附带）：

- AI 生成成功：创建批次及建议列表；
- 应用 AI 切分/要素/关系/图示：上报 `APPLIED`（带 `suggestion_id`）；
- 编辑已应用的 AI 建议核心字段：上报 `MODIFIED`（带 `before_key`/`after_key`）；
- 删除/清空已应用建议：上报 `REJECTED` 或由最终提交派生 `FINAL_DISCARDED`；
- 提交轮次时由后端统一计算最终归类。

## 8. 实施清单（避免遗忘）

- [ ] 新增迁移 `V030__annotation_ai_tracking.sql`：创建 6.1～6.3 三张表及索引，并同步更新 `MysqlTestSchema` / `BackendFlowIntegrationTest` 的迁移清单。
- [ ] 后端新增建议批次/建议/事件仓库与写入接口；前端在 AI 标注生成、应用、修改、删除时埋点。
- [ ] 标注员提交轮次时计算 `final_outcome`（优先 `suggestion_id` 溯源，旧数据/缺溯源使用第 5 节匹配）。
- [ ] 分析中心接口接入采纳率、修改率、利用率、未采纳率，并按 `action`/标注员/时间返回；同时接入 `ai_workspace_draft` 兼容旧数据。
- [ ] 分析中心页面增加“AI 建议采纳情况”图表与口径说明 tooltip，只展示业务指标，不展示 AUC 等开发指标。
- [ ] 补充后端单测（生成/应用/修改/删除/重新生成/提交后删除/旧数据回退匹配）与前端测试、Mock 数据。
- [ ] 后续接入未充分利用的数据：`annotation_diagram`（图示表）、`adjudication_decision` 明细、`diagram_review`、`expert_question`、`learning_record`、`answer_timing` 等。

## 9. 变更记录

| 日期 | 版本 | 说明 |
|---|---|---|
| 2026-12-18 | v1 | 首次明确 AI 建议批次、建议单元、应用/采纳/修改/拒绝定义、指标公式、保守匹配规则与 V030 落库模型 |
