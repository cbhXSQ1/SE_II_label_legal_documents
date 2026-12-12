# 裁定与最终版本重构说明

## 目标

1. 裁定不再只记录“选了谁”，而是记录“改哪个区间、采用谁的哪个值”。
2. 冲突编号、进度、就绪检查使用同一个来源。
3. 逐对一致度和 80% 门禁真正进入流程。
4. 普通标注任务恢复“一份文书”，教学练习继续支持多题目。

## 结构化裁定

`adjudication_decision` 新增字段：

| 字段 | 含义 |
|---|---|
| `conflict_kind` | `CUTTING` / `ELEMENT` / `RELATION` |
| `target_start` / `target_end` | 裁定目标在原文中的区间 |
| `selected_annotator_id` | 采纳的标注员 |
| `selected_payload` | 采纳的值（类型代码、关系表达式等） |

系统尚未上线，不保留旧 `d1..d4` 兼容层；新裁定统一使用 `i-start-end` / `r-start-end-hash`。

## 最终版本生成

`FinalAnnotationComposer` 是唯一生成入口：

1. 以统一切分的段落为骨架，段落 ID 在所有标注员间一致。
2. 每个段落查 `ELEMENT` 裁定：
   - 有裁定：取被选中标注员在该段/区间的标签；
   - 无裁定：取基础标注员标签。
3. `RELATION` 裁定按票数选出关系阶段的标注员，整体采用其关系。
4. **图示是分角色提交的可视化产物**：
   - 标注员提交自己的图示，作为裁定参考；
   - 仲裁员裁定过程中，`DiagramComposer` 按已裁定/无冲突的要素和关系实时生成“裁定图示”；
   - 提交专家或最终确认时，保存仲裁员图示（`author_role=ARBITER`，`authoritative=1`）；
   - 专家收到仲裁员图示，可在回复时提交自己的图示（`author_role=EXPERT`，`authoritative=1`）；
   - 最终版本采用本轮最后一份权威图示，专家提交过则用专家图示。
5. 生成新的 `element_version → relation_version → diagram`，三者都挂在统一切分版本下。

限制：同一轮关系逐条混合采纳尚未实现；当前是“关系阶段整体采用一位标注员”，避免关系节点错链。

## 逐对一致度与 80% 门禁

`/adjudication/interval-conflicts` 返回：

- `pairAgreements`：每一对标注员的一致度/差异度；
- `maxAgreement` / `averageAgreement`；
- `allPairsAboveEighty`。

统一切分生成规则：

- 任意一对一致度都 >80%：允许直接确认统一切分，不要求逐条裁定；
- 只要有一对 ≤80%：必须逐条裁定切分冲突。

## 图示交接

- `GET /adjudication/resolved-diagram`：仲裁员按当前裁定结果实时取得图示；
- `annotation_diagram` 增加 `round_id / author_role / authoritative`；
- 标注员图示 `author_role=ANNOTATOR, authoritative=0`；
- 仲裁员可在裁定页拖动节点后点击“保存裁定图示”，保存 `ARBITER, authoritative=1`；
- 提交专家或最终确认时也会保存当前仲裁员图示；裁定结果变化后旧权威图示自动失效；
- 专家回复可附带图示，保存 `EXPERT, authoritative=1`；
- 最终版本取本轮最新的权威图示（专家提交过则优先专家）。

## 统一冲突统计

`ConflictStatsProvider` 提供每个文书的 `total/decided/pending/expertPending`。
任务进度、裁定页、最终就绪检查共用同一套区间/关系冲突键，不再用“内容不同的轮次数”估算冲突数。

## 单文书约束

普通标注任务：

- 创建/修改时后端强制 `documentIds.size() == 1`；
- 前端创建表单 `multiple-limit=1`，文案明确“只能选择 1 份文书”。

教学练习不在此约束内：一个练习可包含多道题，每道题绑定一份文书。
