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
4. **图示不是独立标注数据**：`DiagramComposer` 根据最终要素和关系生成节点、关系节点和边；
   标注员提交的图示只提供节点坐标作为布局提示。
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

## 统一冲突统计

`ConflictStatsProvider` 提供每个文书的 `total/decided/pending/expertPending`。
任务进度、裁定页、最终就绪检查共用同一套区间/关系冲突键，不再用“内容不同的轮次数”估算冲突数。

## 单文书约束

普通标注任务：

- 创建/修改时后端强制 `documentIds.size() == 1`；
- 前端创建表单 `multiple-limit=1`，文案明确“只能选择 1 份文书”。

教学练习不在此约束内：一个练习可包含多道题，每道题绑定一份文书。
