# AI 标注建议采纳与修改口径定义

日期：2026-12-18
状态：口径基线（后续实现与统计必须遵守本文件）
适用范围：普通标注工作台（`AnnotateView`）中 AI 实际生成的标注建议，即切分、要素、关系三类。
不适用范围：AI 答疑对话、教师 AI 出题、学生 AI 点评、以及当前并非由 AI 生成的论证图示。

## 1. 为什么要先定口径

分析中心需要展示“AI 标注建议”的使用效果，包括生成数量、采纳率、修改率、未采纳率等。如果“采纳”“修改”没有统一定义，不同实现很容易出现：

- 把“拖入人工栏”直接等同于“最终采纳”；
- 把修改理由文案算作修改标签；
- 把重新生成后被覆盖的旧建议继续计入分母；
- 在草稿或未提交轮次上计算采纳率；
- 同一个建议被重复拖入导致重复计数；
- 没有来源记录时把人工写的相同内容误算成 AI 采纳；
- 把系统自动排版的图示误算成 AI 建议，或把拖动图示布局当成“修改 AI 建议”。

因此本文件明确对象、事件、核心字段、匹配规则、指标公式和落库模型。

## 2. 当前 AI 实际生成什么

以 `AnnotateView.vue` 与后端 `AiConversationService` 的实际实现为准，AI 标注栏只有三类建议：

| AI 动作 action | 页面入口 | 结果写入位置 | 是否计入 AI 建议统计 |
|---|---|---|---|
| `CUTTING_ANNOTATE` | 切分页“AI 生成切分” | `aiColumn.segments`（AI 切分卡片） | 是 |
| `ELEMENT_ANNOTATE` | 要素页“AI 生成要素” | `aiColumn.elements`（要素建议卡片） | 是 |
| `RELATION_ANNOTATE` | 关系页“AI 生成关系” | `aiColumn.relations`（关系建议列表） | 是 |
| `STRUCTURED_ANNOTATE` | 历史/兼容动作码，后端当前与要素标注共用同一 prompt 与 `set_ai_element_column` | 同要素 | 归并到要素环节统计，不单独作为图示建议 |

**关于图示：** `AnnotateView` 的“图示”页目前没有 AI 生成图示提示词或 AI 图示栏。图示由人工关系经 `autoLayout(relations, segments)` 确定性排版生成（“重新生成”按钮只是重新自动布局），用户可拖动节点调整坐标（`onDiagramChange`）。因此：

- **图示不纳入“AI 建议采纳/修改”统计**；
- 拖动节点布局不属于 AI 建议修改；
- 图示质量在分析中心的“标注质量分析”中通过图示结构指标、标注员图示一致度、权威图示/图示审查等单独评估；
- 如果未来新增“AI 生成图示结构建议”，必须新增对应 action、图示建议单元定义、`core_key_version` 后再纳入本口径，不得沿用当前版本默默计算。

## 3. 基本单位与术语

### 3.1 AI 建议批次（Batch）

一次 AI 生成调用成功返回的全部建议，记为一个批次 `batch_id`。失败、超时、格式校验不通过的调用不计入 AI 建议批次（仅可做诊断日志）。

同一 `(task_id, document_id, round_type, account_id, action)` 下可能多次生成：

- 只有**提交前最后一次生成且仍处于有效状态的批次**进入“最终采纳/修改/未采纳”的评估分母；
- 之前的批次状态记为 `SUPERSEDED`（被新建议覆盖），不进入最终利用率分母，但保留用于统计“AI 调用次数/重新生成次数”；
- 未提交、草稿状态下的批次只计入“生成/草稿”统计，不进入最终采纳率分母；
- 要素重新生成会清空关系 AI 栏（现有逻辑），因此被清空的关系 AI 批次按 `SUPERSEDED`/失效处理，不进入最终评估。

### 3.2 AI 建议单元（Suggestion）

批次内的每一条建议称为一个建议单元，拥有稳定标识 `suggestion_id`，并计算不可变的 `core_key`（核心语义键）。

| 环节 action | 一个建议单元是什么 | 核心字段（参与 core_key 比较） | 非核心字段（不构成修改） |
|---|---|---|---|
| `CUTTING_ANNOTATE` | 一张 AI 切分卡片（对应原文一个连续区间 `[start,end)`） | 原文起止偏移 `start:end`（由 `normalizeAiCuts` 规范化到当前原文） | 切分理由 `cutReason` 文案、卡片展示样式、拖拽顺序、多选顺序 |
| `ELEMENT_ANNOTATE` | 对一个段落/区间的一个要素建议 | 锚点（区间或对应的稳定段落锚点）+ 要素类型码（含基础类型与子类型，如 `SM`、`GM-L`） | 理由文字 `reason` 的润色/增删；展示顺序 |
| `RELATION_ANNOTATE` | 一条关系表达式，如 `S(P1,P2)` | 关系类型 + 成员编号及顺序（见 3.3） | 空白、全半角、大小写、展示顺序 |

批次生成时对完全相同的 `core_key` 去重，同一批次内重复建议只计 1 条。

### 3.3 关系规范化规则（关系 core_key）

以系统现有 `normalizeRelationCanonical` 的输出为准：

- 类型字母统一大写；
- 去除成员之间的空白，全角/半角分隔符统一为英文逗号；
- 成员按原顺序保留（当前版本中 `S(P1,P2)` 与 `S(P2,P1)` 是不同关系；`J/I` 在业务语义上虽为多命题组合，但 v1 口径仍以规范化输出的顺序作为 core_key，避免与现有表达式持久化格式不一致）。

后续若改变关系规范化语义（例如让 `J/I` 成员无序比较），必须升级 `core_key_version` 并在本文档记录变更。

### 3.4 要素锚点规则

- 要素建议的核心锚点是“建议对应的原文区间/段落”；若段落 ID 因切分变更而重排，应优先用原文区间或稳定的文本位置作锚点，区间/段落不可对齐时以当前提交时的段落 ID 为兜底；
- 修改锚点（把建议应用到另一段）或修改类型/子类型均算修改；
- 只修改 `reason` 理由文字不算修改。

## 4. 切分环节的采纳与修改判定

切分的交互与要素/关系不同：AI 切分卡片通过拖入/应用到人工切分栏时，`replaceHumanWithAiCut(card)` 会用卡片的 `[start,end)` 替换人工栏中与之重叠的片段，可能切掉/拆开/合并人工已有片段；用户之后还可以继续在原文上切分、合并、拆分、删除或调整切分理由，最终提交的是 `pieces` / `segments` 的区间列表。因此切分必须按“AI 切分卡片 vs 最终提交切分分段”判定。

### 4.1 事件定义

- `GENERATED`：`set_ai_cutting_column` 成功写入 `aiColumn.segments` 后，按规范化后的每张 AI 切分卡片生成建议单元，`core_key = CUT|start:end`；
- `APPLIED`：用户把 AI 切分卡片拖入人工切分栏时，按卡片记录应用事件；一次多选拖动包含 N 张卡片则记录 N 条 `APPLIED`；同一 `suggestion_id` 重复拖入去重，只记第一次；
- `MODIFIED`：切分卡片本身在提交前没有独立编辑入口；用户在人工栏对已应用的切分做拆分/合并/改边界，属于最终结果与 AI 建议的比较，在提交时记为 `FINAL_MODIFIED`，不要求在每次拖选时猜测编辑的是哪张 AI 卡片；
- `SUPERSEDED`：再次点击“AI 生成切分”后，旧批次记为 `SUPERSEDED`。

### 4.2 提交时最终归类（以提交的切分轮为准）

对有效批次中的每张 AI 切分卡片 `C = [start,end)`：

1. **最终采纳 `FINAL_ADOPTED`**：该卡片有 `APPLIED` 记录且没有被移除/拒绝记录，并且最终提交中存在一个分段，其区间与 `[start,end)` **完全相同**（`final.start == start && final.end == end`，文本由同一原文派生，不另比较理由）。
2. **修改后采纳 `FINAL_MODIFIED`**：该卡片有 `APPLIED` 记录且没有被移除/拒绝记录，不存在完全相同的分段，但最终提交中存在至少一个分段与 `[start,end)` 有区间交集（`final.start < end && final.end > start`），即该卡片所覆盖的原文仍被某个人工分段使用，只是边界发生了变化（拆分、合并、扩展、收缩等）。
   - 修改后采纳按 AI 卡片去重，**每张 AI 卡片最多计 1 次**；一张 AI 卡片被拆成多段、或与相邻段合并，都只算这一张卡片“修改后采纳”，不按最终分段数放大。
3. **未采纳 `FINAL_DISCARDED`**：以上均不满足，包括：
   - 生成了但未拖入（没有 `APPLIED` 记录），即使最终人工分段恰好与 AI 区间完全相同，也**不算 AI 采纳**，只记 `coincidental_match = true` 供审计；
   - 拖入后又删除/合并/覆盖成完全不含该区间的新切分（有移除/拒绝记录）；
   - 重新生成前的旧批次（归为 `SUPERSEDED`，不进入本批分母）。

> **为什么必须看 APPLIED**：如果只看最终内容相等，用户完全可能不看 AI 建议、自己独立标出与 AI 相同的切分，这时不能算 AI 的功劳。因此切分采纳必须同时满足“用户确实应用过这张 AI 卡片（`APPLIED`）+ 最终提交中保留对应区间（完全相同或边界变化后仍有交集）”。没有 `APPLIED` 的纯内容一致只作为 `coincidental_match`，不计入采纳率。

### 4.3 切分示例

| AI 卡片 | 用户操作与最终提交 | 判定 |
|---|---|---|
| `[10,25)` | 拖入人工栏，未再改动，最终有 `[10,25)` | `FINAL_ADOPTED` |
| `[10,25)` | 拖入后拆成 `[10,18)`、`[18,25)` | 有 APPLIED，有交集但无完全相同 → 1 次 `FINAL_MODIFIED` |
| `[10,25)` | 拖入后与相邻段合并为 `[5,30)` | 有 APPLIED，有交集 → 1 次 `FINAL_MODIFIED` |
| `[10,25)` | 拖入后把结束位置调整为 `[10,22)` | 有 APPLIED，有交集 → 1 次 `FINAL_MODIFIED` |
| `[10,25)` | 拖入后删除，该区间最终无分段覆盖 | 有移除记录/无交集 → `FINAL_DISCARDED` |
| `[10,25)` | 只改了切分理由文字，区间未变 | `FINAL_ADOPTED`（理由非核心字段） |
| `[10,25)` | **未拖入**，但最终人工独立标出了 `[10,25)` | `FINAL_DISCARDED`（无 APPLIED，记录 `coincidental_match = true`，不算采纳） |

## 5. AI 建议生命周期事件（要素与关系）

要素与关系的 AI 建议单元拥有独立 UA 卡片/条目，事件更直接：

| 事件/状态 | 触发时机 | 是否进入最终采纳率分母 | 说明 |
|---|---|---|---|
| `GENERATED` | AI 成功返回并写入 AI 标注栏 | 仅提交前的最终有效批次进入 | 记录 `item_count`、`provider_id`、`model`、`prompt_version`、`usage_json` |
| `SUPERSEDED` | 同范围同环节再次生成，旧批次被覆盖 | 否 | 旧批次保留用于统计重新生成次数 |
| `APPLIED`（应用） | 用户把某条 AI 建议拖入/点击应用到人工栏（“应用到 P×”/“添加关系”） | 否（中间行为） | 同一 `suggestion_id` 重复应用去重；**应用 ≠ 采纳**，但它是归因的前置条件 |
| `MODIFIED`（修改） | 已应用的建议在提交前修改核心字段 | 最终由 `FINAL_MODIFIED` 计入 | 记录修改前后 `core_key` 摘要；修改理由/样式/位置不算 |
| `REJECTED`（显式拒绝） | 用户明确删除/忽略某条已应用或已生成的 AI 建议 | 最终归为未采纳 | 若界面没有单条拒绝入口，由提交时 `FINAL_DISCARDED` 派生 |
| `FINAL_ADOPTED`（最终采纳） | 有 `APPLIED` 记录，且最终提交中仍存在该建议、核心字段未改变 | 是（分子） | 严格采纳；理由文字变化仍算最终采纳 |
| `FINAL_MODIFIED`（修改后采纳） | 有 `APPLIED` 记录，最终提交中存在由该建议修改而来的项，核心字段已改变 | 是（分子） | 优先依据 `suggestion_id` 溯源；无溯源时使用第 6 节保守匹配规则 |
| `FINAL_DISCARDED`（未采纳） | 未应用、最终提交无对应项，或应用后又被移除 | 是（分母中的其余部分） | 未应用但最终内容相同的，只记 `coincidental_match = true`，不算采纳 |

### 5.1 关键判定规则

1. **应用不等于采纳**：拖入人工栏后又删除，最终仍是 `FINAL_DISCARDED`。
2. **没有 APPLIED 就不算采纳**：无论切分、要素还是关系，只有用户确实应用过该条 AI 建议（有 `APPLIED` 记录且未被移除/拒绝），最终内容与 AI 相同或相近才有可能归因给 AI；用户完全独立标注出与 AI 一样的结果，只能记为 `FINAL_DISCARDED` 并附 `coincidental_match = true`。这样不会把人工独立完成的工作算成 AI 采纳率。
3. **最终采纳看最终提交**：只有已提交轮次参与最终采纳率；草稿、进行中、已撤回轮次只展示“生成/草稿期应用”数量，不进入最终分母。
4. **先溯源，后语义匹配**：新数据优先通过 `suggestion_id` 贯穿“生成 → 应用 → 修改 → 提交结果”；旧数据或暂未带溯源的前端提交，允许按第 6 节语义匹配做保守推断，并标记 `source = DRAFT_DIFF`，但该参考值不混入主采纳率。
5. **修改理由不算修改**：要素建议只改 `reason` 文字、关系建议只改空白/大小写都不算 `MODIFIED`。
6. **重新生成**：旧批次记 `SUPERSEDED`，不作为最终采纳率分母；新批次中若重新生成出相同 `core_key`，按新批次独立建议计算。
7. **人工补充不算未采纳**：最终提交里人工新增的项如果没有匹配任何 AI 建议，只按对应 AI 建议本身是否匹配来归类，不改变其他建议的分母。
8. **要素重新生成会清空关系 AI 栏**：清空时旧关系批次记 `SUPERSEDED`，不进入最终分母；用户需要重新生成关系。

## 6. 无事件溯源旧数据的处理（不计算“采纳率”）

在 `annotation_ai_event` 事件数据尚未覆盖的历史数据上，只有 `ai_workspace_draft`（最后一次 AI 草稿）与最终 `annotation_submission.content`，无法知道每条 AI 建议是否被用户应用过，因此**不能计算可归因的 AI 采纳率/修改率**。旧数据只允许生成“AI 草稿内容一致参考值”：

- 将 AI 草稿中的建议与最终提交做内容匹配，统计**内容一致/相似**情况；
- 明确标记 `source = DRAFT_DIFF`，界面文案不得叫“AI 采纳率”，只能叫“AI 草稿内容重合度（未归因，仅供参考）”；
- 不与 `EVENT` 口径的数据混合计算主指标；没有事件记录的旧任务，主 KPI 显示 `—` / “暂无 AI 建议采纳记录”，而不是用内容相同推断“采纳”。

这样可以从规则上避免“用户独立标出与 AI 相同的结果被算成 AI 采纳”的问题。新数据上线后，`EVENT` 口径要求：
- 切分：`APPLIED` 记录存在 + 最终区间完全相同（采纳）或与最终分段有交集（修改后采纳）；
- 要素/关系：`suggestion_id` 有 `APPLIED` 且未 `REJECTED`，最终提交中保留对应 core_key（采纳）或保留修改后溯源（修改后采纳）。

## 7. 指标公式（面向教师/管理员展示）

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

| 环节 | 场景 | 最终结果 | 展示指标 |
|---|---|---|---|
| 切分 | 生成 3 张卡片，应用 2 张且未改，提交 | 2 adopted, 0 modified, 1 discarded | 严格采纳率 66.7%，利用率 66.7%，未采纳率 33.3% |
| 切分 | 卡片 `[10,25)` 应用后被拆成两段提交 | 0 adopted, 1 modified, 0 discarded | 修改后采纳率 100%，利用率 100% |
| 切分 | 卡片 `[10,25)` **没有拖入**，最终人工独立标出了 `[10,25)` | 0 adopted, 0 modified, 1 discarded（`coincidental_match = true`） | 采纳率 0%，不计 AI 功劳 |
| 要素 | 生成 2 条，应用 1 条但改了类型，提交 | 0 adopted, 1 modified, 1 discarded | 严格采纳率 0%，修改后采纳率 50%，利用率 50%，修改比例 100% |
| 关系 | 应用 1 条后提交前删除 | 0 adopted, 0 modified, 1 discarded | 交互应用率 100%，利用率 0% |
| 切分 | 生成两次：第一次 5 张被覆盖，第二次 3 张提交时应用 2 张且未改 | 旧批次 SUPERSEDED；A=3；2 adopted | 生成建议数 8，有效建议数 3，严格采纳率 66.7% |
| 要素 | 只把 `reason` 文案改短（且已应用） | 仍为 FINAL_ADOPTED | 严格采纳率不变 |

## 8. 落库模型（迁移 V030 计划）

为避免统计口径将来再次丢失，新增以下表（具体字段以迁移脚本为准，但语义不得弱化）：

### 8.1 `annotation_ai_batch`

| 字段 | 说明 |
|---|---|
| `batch_id` PK | 批次 ID |
| `task_id` / `document_id` / `round_id` / `round_type` | 归属范围 |
| `account_id` / `identity` | 触发 AI 的标注员会话 |
| `action` | `CUTTING_ANNOTATE` / `ELEMENT_ANNOTATE` / `RELATION_ANNOTATE`（`STRUCTURED_ANNOTATE` 归并为要素） |
| `provider_id` / `model` / `prompt_version` | AI 来源 |
| `usage_json` | Token 用量等原始 usage |
| `item_count` | 本批次建议数 |
| `status` | `ACTIVE` / `SUPERSEDED` / `DRAFT` |
| `generated_at` | 生成时间 |

### 8.2 `annotation_ai_suggestion`

| 字段 | 说明 |
|---|---|
| `suggestion_id` PK | 建议单元 ID |
| `batch_id` FK | 所属批次 |
| `action` | 标注环节 |
| `ordinal` | 批次内序号 |
| `core_key` | 规范化核心语义键（切分为 `CUT|start:end`） |
| `core_key_version` | 口径版本，v1 = 1 |
| `content_json` | 建议原始内容（用于展示/回溯，不参与等值判断） |
| `applied` | 是否有应用记录（无 APPLIED 不得判为采纳/修改后采纳） |
| `removed` | 应用后是否被移除/拒绝（有则归为未采纳，不再携带归因） |
| `final_outcome` | `PENDING` / `FINAL_ADOPTED` / `FINAL_MODIFIED` / `FINAL_DISCARDED` |
| `coincidental_match` | 未应用但最终内容与建议相同，仅作审计标记，不改变未采纳结论 |
| `matched_submission_item` | 可选的最终提交对应项摘要 |
| `created_at` / `evaluated_at` | 时间 |

### 8.3 `annotation_ai_event`

| 字段 | 说明 |
|---|---|
| `event_id` PK | 事件 ID |
| `suggestion_id` / `batch_id` | 关联建议/批次 |
| `task_id` / `document_id` / `round_type` / `account_id` | 查询维度 |
| `action` | 标注环节 |
| `event_type` | `APPLIED` / `MODIFIED` / `REJECTED` / `SUPERSEDED` 等 |
| `before_key` / `after_key` | 修改前后核心键摘要 |
| `metadata_json` | 补充信息 |
| `created_at` | 事件时间 |

索引：`batch_id`、`suggestion_id`、`(task_id, document_id, created_at)`、`(account_id, created_at)`、`(action, event_type)`。

### 8.4 提交时评估

- 标注员提交轮次时，后端根据当前有效批次、`APPLIED`/`REJECTED` 事件和最终提交内容计算每条建议的 `final_outcome`，写入 `annotation_ai_suggestion`；
- **没有 `APPLIED` 记录的建议一律不得判为 `FINAL_ADOPTED`/`FINAL_MODIFIED`**；即使最终内容与 AI 完全一致，也只记 `FINAL_DISCARDED` + `coincidental_match = true`；
- 切分最终归类严格按第 4 节执行：有 APPLIED 且未移除 + 完全相等 = 采纳；有 APPLIED 且未移除 + 有区间交集 = 修改后采纳；否则未采纳；
- 若提交后又因“退回修改/重开轮次”重新提交，则对新一轮最终提交重新评估；每一轮评估与对应 submission 绑定，不直接丢弃历史评估。

## 9. 前端埋点契约（约定）

在普通标注工作台 AI 栏发生以下操作时上报结构化事件（或随草稿/提交请求附带）：

- AI 生成成功：创建批次及建议列表（切分/要素/关系）；
- 应用 AI 切分卡片：拖入/多选拖入时按卡片上报 `APPLIED`（带 `suggestion_id`）；
- 应用 AI 要素/关系：点击“应用到 P×”/“添加关系”时上报 `APPLIED`（带 `suggestion_id`）；
- 编辑已应用的 AI 要素类型/锚点、关系类型/成员：当前 v1.2 首个实现版本前端只上报 `APPLIED`，`MODIFIED`/`REJECTED` 接口已支持但暂未单独埋点，由提交评估时按“APPLIED + 最终内容差异”派生 `FINAL_MODIFIED` / `FINAL_DISCARDED`；后续可补充显式事件提高归因精度；
- 删除/清空已应用建议：未单独上报时由最终提交派生 `FINAL_DISCARDED`；
- 提交轮次时由后端按 `APPLIED` 事件与最终内容执行评估并回写 `final_outcome`（切分的拆分/合并/改边界在此时与 `APPLIED` 记录比对；未应用但内容一致只记 `coincidental_match`，不算采纳）；
- 图示页拖动节点/点击“重新生成”不上报 AI 建议事件（因为图示不是 AI 建议）。

## 10. 实施清单（避免遗忘）

- [x] 新增迁移 `V030__annotation_ai_tracking.sql`：创建 8.1～8.3 三张表及索引，并同步更新 `MysqlTestSchema` / `BackendFlowIntegrationTest` 的迁移清单。
- [x] 后端新增建议批次/建议/事件仓库与写入接口（`POST /app/ai/annotation-batches`、`POST /app/ai/annotation-events`）；前端在 AI 标注生成、应用时埋点（仅切分/要素/关系，不包含图示），`MODIFIED`/`REJECTED` 事件接口已预留。
- [x] 标注员提交轮次后由分析接口评估并回写 `final_outcome`（切分严格按第 4 节；要素/关系优先 `suggestion_id` 溯源；所有采纳/修改后采纳均要求有 APPLIED 且未移除；无 APPLIED 的内容一致仅记 `coincidental_match`；旧数据 `adoption.available=false`，不计算主采纳率）。
- [x] 分析中心接口接入采纳率、修改率、利用率、未采纳率，并按 `action` 返回；同时返回 `workspaceDraftCount`。
- [x] 分析中心页面增加“AI 建议采纳情况”图表与口径说明，只展示业务指标，不展示 AUC 等开发指标。
- [x] 补充后端单测（切分原样采纳/拆分/合并/删除/重生成/未应用巧合；要素与关系生成/应用/修改/删除；SUPERSEDED/草稿；无批次 available=false）与前端测试、Mock 数据。
- [x] 接入未充分利用的数据：`annotation_diagram`（图示表，优先用于结构指标与图示一致度）、`adjudication_decision` 明细（`decisionStats`）、`diagram_review` / `expert_question` / 最终版本（`qualityMetrics`）、`ai_message` 模型/Token（`byModel`）、`learning_record` 与 `answer_timing`（教学学习投入与材料完成）。
- [ ] 如未来新增 AI 图示建议，单独评审并升级 `core_key_version` 后再纳入 AI 建议口径。
- [ ] 后续增强：前端显式上报 `MODIFIED`/`REJECTED` 事件、按任务/标注员细分采纳维度、旧数据 `DRAFT_DIFF` 参考展示（仅参考不并入主采纳率）。

## 11. 变更记录

| 日期 | 版本 | 说明 |
|---|---|---|
| 2026-12-18 | v1 | 首次明确 AI 建议批次、建议单元、应用/采纳/修改/拒绝定义、指标公式、保守匹配规则与 V030 落库模型 |
| 2026-12-18 | v1.1 | 明确切分按“AI 卡片 vs 最终分段 + APPLIED 溯源”判定采纳/修改；纠正 `STRUCTURED_ANNOTATE` 为要素别名；确认图示由人工关系自动排版生成，不纳入 AI 建议采纳/修改统计 |
| 2026-12-18 | v1.2 | 采纳/修改后采纳必须绑定 `APPLIED` 溯源且未移除；未应用但最终内容相同的仅记 `coincidental_match` 并判为未采纳；旧数据不计算主采纳率，仅提供未归因的草稿内容重合参考值 |
| 2026-12-18 | v1.2 实现 | 落地 V030 三表、`/ai/annotation-batches` 与 `/ai/annotation-events` 接口、分析中心采纳指标/模型 Token/裁定统计/审查质量、教学学习投入及前端分析图表与埋点；当前前端仅上报 `APPLIED`，`MODIFIED`/`REJECTED` 由提交评估派生 |
