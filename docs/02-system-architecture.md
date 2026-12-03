# 系统架构与实现契约

```mermaid
flowchart LR
    U((用户)) -->|计划与执行| W((Web))
    W -->|同源 REST 与会话| S((Spring Boot))
    S -->|MyBatis| D((PostgreSQL))
    S -->|Chat Completions| L((模型))
    F((本地资料)) -->|浏览器提取，用户选取文字| W
    W -->|回环 HTTP 与配对令牌| A((Agent 主进程))
    A <-->|受限 IPC| E((Agent 窗口))
    U -->|授权与预览确认| E
    A -->|文件批次与任务关联| P((本机任务目录))
    A -->|系统默认应用| T((编辑器或阅读器))
```

Web 使用 Vue 3、TypeScript 和 Vite。Spring Boot 统一校验计划与模型结果，持有模型凭据。PostgreSQL 经 MyBatis 按种类保存记录。Electron 和 Node.js 处理需要本机权限的操作。Web 对用户确认的资料提取文字。模型请求可包含这些文字，本地目录和配对令牌在设备内使用。

## 记录与事务

- **目标与待办。** 目标保存路线、交付、期限、预算和修订号。待办保存稳定 ID、可选目标、安排日期、原估时、剩余时间、完成标准与内容修订号。规则检查目标期限和每日预算。
- **行动与材料。** 行动保存执行日期、实际时间、结果及证据。补记和复习追加历史。材料包和练习单按任务及内容修订复用，纯改期沿用已有材料。
- **写入与草案。** 写入带 `Idempotency-Key`，同键不同载荷返回 409。草案先预览，提交时校验基准修订。调整草案按有效输入摘要复用。当前模型调用在 HTTP 请求内等待。结果和缓存按各接口规则落库。
- **撤销。** 删除计划在同一事务归档目标并撤下关联待办，保留行动和目录。重置计划也使此前工作台的未确认计划草案失效。撤销仅恢复最近一次移除。

## 主要接口

以下业务路径均相对于 `/api/v1`。

| 入口 | 用途 |
| --- | --- |
| `/session`、`/goals`、`/goals/{id}/overview` | 会话、计划列表及计划明细。 |
| `/plans/routes` → `/plans/preview` → `/plans/confirm` | 比较路线、预览所选路线的待办、提交正式安排。 |
| `/goals/{id}/adjustments`、`/goals/{id}/reviews`、`/goals/{id}/changes` | 新想法预览、日结、应用结构化变更。 |
| `/tasks`、`/tasks/{id}/activities`、`/archive` | 列出或编辑待办、行动记录、完成归档。 |
| `/packs/prepare`、`/tasks/{id}/worksheet`、`/tasks/{id}/assessment` | 备料、练习单和证据评估。 |
| `/workspace/remove`、`/workspace/undo` | 支持取消、批量删除、单计划删除、只重置计划及整工作台重置。撤销查询与执行共用同一路径，分别使用 GET 和 POST。 |

Agent 的回环服务校验来源和配对令牌。`/task/start` 复用已关联目录，首次写入先预览。文件批次支持相对路径、文本和二进制，校验路径与容量，拒绝覆盖，部分失败时回滚本批文件。任务目录关联随本地配置保存。Agent 可预览本地文本及 PDF，将结构化题单排为 A4 PDF，并导出已完成任务的材料和来源。
