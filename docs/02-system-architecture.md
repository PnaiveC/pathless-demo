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

Web 使用 Vue 3、TypeScript 和 Vite。服务端基于 Java 25 LTS 和 Spring Boot 4.1，统一校验计划与模型结果，持有模型凭据。PostgreSQL 17 按种类保存记录，Flyway 管理数据库迁移。Electron 和 Node.js 处理需要本机权限的操作，开发与 CI 使用 Node.js 26 LTS。Web 对用户确认的资料提取文字。模型请求可包含这些文字，本地目录和配对令牌在设备内使用。具体版本见[依赖升级记录](archive/2026-12-05-dependency-upgrade.md)。

## 记录与事务

- **目标与待办。** 目标保存路线、交付、期限、预算和修订号。待办保存稳定 ID、可选目标、安排日期、原估时、剩余时间、完成标准与内容修订号。规则检查目标期限和每日预算。
- **行动与材料。** 行动保存执行日期、实际时间、结果及证据。补记和复习追加历史。材料包和练习单按任务及内容修订复用，纯改期沿用已有材料。
- **写入与草案。** 写入带 `Idempotency-Key`，同键不同载荷返回 409。草案先预览，提交时校验基准修订。调整草案按有效输入摘要复用。新计划路线、预览与任务资料通过 PostgreSQL 队列生成。读取来源和等待模型在写事务之外进行，发布结果时重新检查任务版本。调整计划与成果评估继续使用原请求入口。
- **撤销。** 删除计划在同一事务归档目标并撤下关联待办，保留行动和目录。重置计划也使此前工作台的未确认计划草案失效。撤销仅恢复最近一次移除。

## 主要接口

以下业务路径均相对于 `/api/v1`。

| 入口 | 用途 |
| --- | --- |
| `/session`、`/goals`、`/goals/{id}/overview` | 会话、计划列表及计划明细。 |
| `/plans/routes` → `/plans/preview` → `/plans/confirm` | 比较路线、预览所选路线的待办、提交正式安排。 |
| `/generations`、`/generations/{id}` | 提交和读取后台进度。可请求取消、重试或应用当前任务补充预览。 |
| `/goals/{id}/adjustments`、`/goals/{id}/reviews`、`/goals/{id}/changes` | 新想法预览、日结、应用结构化变更。 |
| `/tasks`、`/tasks/{id}/activities`、`/archive` | 列出或编辑待办、行动记录、完成归档。 |
| `/packs/prepare`、`/tasks/{id}/worksheet`、`/tasks/{id}/assessment` | 备料、练习单和证据评估。 |
| `/workspace/remove`、`/workspace/undo` | 支持取消、批量删除、单计划删除、只重置计划及整工作台重置。撤销查询与执行共用同一路径，分别使用 GET 和 POST。 |
| `/workspace/resetPlans`、`/workspace/reset` | 读取确认框中要显示的计划和待办数量。 |

Agent 的回环服务校验来源和配对令牌。`/task/start` 复用已关联目录，也可打开本次同步的练习子目录。`/task/sync` 在本机确认后保存版本化批次，回执随本地配置保存。文件批次支持相对路径、文本和二进制，校验路径与容量，拒绝覆盖，部分失败时回滚本批文件。同名冲突可以确认另存。Agent 可预览本地文本及 PDF，将结构化题单排为 A4 PDF，并导出已完成任务的材料和来源。

## 学习工作台

`GET /api/v1/learning` 汇总可见步骤、当前修订的资料类型和带证据或评估的行动。正文按所选步骤读取。已配对的网页向 Agent 发起 `POST /task/evidence`，桌面文件选择器在本机读取文字，用户确认后返回摘录。请求与桌面确认通过一次性标识关联，回传前再次检查配对。取消返回空文字，断开连接释放等待。网页将摘录追加到当前步骤的证据草稿。
