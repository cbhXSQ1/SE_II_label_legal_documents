# 接口返回结构约定

本文件是前后端唯一的返回结构约定。新增接口必须遵守，评审时按此检查。

## 1. JSON 接口统一使用 `AppResult<T>`

所有业务 JSON 接口（`@RestController`）返回：

```json
{
  "success": true,
  "message": "成功",
  "data": {},
  "allowedActions": []
}
```

- 成功：`success=true`，`message` 固定为“成功”，`data` 为业务对象或 `null`。
- 业务失败：`success=false`，`message` 为可直接展示的中文原因，`data=null`。
- `allowedActions` 只描述当前身份在当前状态可执行的动作，由服务端生成，前端不得自行推断。
- 前端 `src/api/request.js` 只解包这一种结构；不得新增第二种顶层字段。

## 2. 分页统一使用 `PageResult<T>`

`data` 为分页数据时必须是：

```json
{ "records": [], "total": 0, "page": 1, "size": 20 }
```

- `total` 必须是**当前过滤条件**下的总条数，不是当前页条数，也不得在服务层用 `records.size()` 覆盖。
- 先在 SQL 分页、再在 Java 里过滤的接口必须把过滤条件下推到 SQL，否则 `total` 与页内容不一致。
- `size` 统一由 `PageResult.normalizeSize` 限制在 100 以内。

## 3. 非分页列表

小型枚举/选项/通知列表可以直接返回 `List<T>`，但必须包在 `AppResult` 里，并保持元素字段稳定。

## 4. 文件下载

二进制下载是唯一例外：

- 成功：`ResponseEntity<byte[]>` + `Content-Disposition`；
- 失败：仍返回 `AppResult<Void>`（JSON），由全局异常/服务层统一转换。

## 5. HTTP 状态码

- 会话失效 / 未登录：`401`，`message` 为“登录已失效，请重新登录”。
- 其他业务失败：`200` + `success=false`。前端已按该约定提示，不再区分 400/409。
- 未知路径：`404`。

## 6. DTO 字段

- JSON 字段只由 record 组件决定；兼容用的 `xxx()` 方法仅服务 Java 调用方，不参与序列化。
- 同一语义只保留一个字段名。禁止在同一 DTO 里同时放 `id` 与 `taskId`、`name` 与 `title` 两套字段。
- 新增字段必须同步更新前端 `src/mock/handlers.js` 与契约测试。

## 7. 检查清单

- [ ] Controller 方法返回 `AppResult<T>`（下载除外）。
- [ ] 分页 `total` 与过滤条件同源。
- [ ] 失败文案是中文、可直接展示。
- [ ] 没有新增顶层包装字段。
- [ ] 前端 mock 与真实接口字段一致。
