# 03｜Personal Agent 技术设计

> 版本：V1.0 初步设计\
> 平台：Windows\
> 形态：独立小型桌面应用；托盘后置\
> 技术：Electron + Vue 3 + Node.js + TypeScript

## 1. 产品职责

Personal Agent 是个人工作台的本地执行伴侣，负责在用户授权范围内准备本地工作材料。

它不是一个拥有整台电脑任意操作权限的通用 AI Agent。

V1 重点：

- 选择授权工作目录。
- 创建目录和文件。
- 写入 Markdown 和代码模板。
- 创建简单项目结构。
- 打开指定文件和目录。
- 查看本地操作记录。
- 与 Web 工作台建立受保护连接。

暂不负责：

- 安装 Go、Java、Node 等开发环境。
- 修改 PATH、注册表或系统配置。
- 自动执行任意命令或脚本。
- 未经确认修改已有项目。
- 任意浏览用户电脑文件。

## 2. 三层结构

### Desktop Host

由 Electron 提供：

- 应用启动和退出。
- 窗口生命周期。
- Preload 和 IPC。
- 安装包与后续更新。
- 后续托盘和开机启动。

### Agent Core

独立 TypeScript 模块：

- Tool Registry。
- 工具参数 Schema。
- 权限校验。
- 工作目录管理。
- 文件操作。
- 操作日志。
- 统一执行结果。

Core 不直接依赖 Electron API，便于测试和未来替换桌面外壳。

### Renderer

Vue 3 界面：

- 概览和 Agent 状态。
- 工作目录选择与管理。
- 操作记录。
- 设置。
- 连接状态和错误提示。

Renderer 不直接访问 Node.js 文件系统。

## 3. 建议目录结构

``` text
personal-agent/
├── src/
│   ├── main/
│   │   ├── index.ts
│   │   ├── window/
│   │   ├── ipc/
│   │   └── lifecycle/
│   ├── preload/
│   │   └── index.ts
│   ├── renderer/
│   │   ├── pages/
│   │   ├── components/
│   │   ├── stores/
│   │   └── router/
│   ├── core/
│   │   ├── registry/
│   │   ├── tools/
│   │   │   ├── filesystem/
│   │   │   ├── workspace/
│   │   │   └── application/
│   │   ├── permissions/
│   │   ├── workspace/
│   │   ├── audit/
│   │   └── result/
│   ├── server/
│   │   ├── routes/
│   │   ├── auth/
│   │   └── middleware/
│   └── shared/
│       ├── schemas/
│       └── types/
├── tests/
│   ├── unit/
│   ├── integration/
│   └── security/
├── package.json
└── README.md
```

这只是建议结构。初始化时可以根据选定的 Electron + Vue
脚手架做适配，不要为了完全符合目录图而与脚手架对抗。

## 4. 工具接口原则

每个工具必须定义：

- 唯一名称。
- 描述。
- 参数 Schema。
- 权限要求。
- 是否需要用户确认。
- 执行逻辑。
- 统一返回结构。

概念示例：

``` ts
type ToolResult<T> = {
  success: boolean
  data?: T
  error?: {
    code: string
    message: string
  }
  operationId: string
}

interface AgentTool<TInput, TOutput> {
  name: string
  description: string
  inputSchema: unknown
  requiresConfirmation: boolean
  execute(input: TInput, context: ToolContext): Promise<ToolResult<TOutput>>
}
```

实际实现应使用 Zod 或同类 Schema 库，避免把 `unknown` 当作最终验证方案。

## 5. V1 工具清单

  工具                      作用                   权限要求
  ------------------------- ---------------------- ------------------------------
  `get_agent_status`        查询 Agent 状态        无
  `list_workspaces`         列出用户授权工作目录   仅已授权目录
  `select_workspace`        用户选择工作目录       用户主动操作
  `create_directory`        创建目录               授权目录内
  `create_file`             创建新文件             授权目录内；冲突时拒绝或确认
  `write_file`              写入文件               覆盖已有文件需确认
  `list_directory`          列出授权目录内容       授权目录内
  `open_file`               打开指定文件           授权目录内
  `open_folder`             打开指定目录           授权目录内
  `get_operation_history`   查询操作记录           本地数据

不要在 V1 暴露 `execute_command`、任意
shell、任意脚本或任意路径访问工具。

## 6. 权限模型

建议以“用户授权的 Workspace”为安全边界。

Workspace 至少记录：

- workspaceId
- displayName
- canonicalPath
- createdAt
- permissionStatus

文件操作时：

1. 校验 workspace 是否已授权。
2. 将输入路径解析为规范化绝对路径。
3. 确认最终路径仍在授权目录内部。
4. 检查符号链接和路径穿越风险。
5. 检查目标文件是否已存在。
6. 按工具规则决定是否需要用户确认。
7. 执行后写入操作日志。

不能仅通过字符串前缀判断路径是否在授权目录内。

## 7. 本地通信

### Electron 内部

Renderer → Preload → IPC → Agent Core。

Preload 只暴露明确列出的操作，例如：

- `agent.getStatus()`
- `agent.listWorkspaces()`
- `agent.selectWorkspace()`
- `agent.getOperationHistory()`

不暴露通用 `ipcRenderer.send` 或任意 Node.js API。

### Web 工作台

Web → localhost HTTP API → Agent Core。

建议：

- 只监听 `127.0.0.1`。
- 配对时由用户确认连接。
- 使用随机配对令牌。
- 令牌应可撤销，避免写入 URL 或日志。
- 校验请求来源和 Host。
- 使用请求 ID 防止重复提交。
- 对有副作用的操作提供预览/确认机制。
- API 仅暴露 Agent 工具白名单。

Web 与 Electron 内部调用同一套 Core 方法。

## 8. 本地存储

初步建议：

- 用户设置和非敏感偏好：JSON。
- 授权工作目录：本地配置，敏感信息谨慎存储。
- 操作历史：可使用 SQLite；若初期操作量极少，也可先用结构化日志文件。
- 不将大体积项目文件复制到 Agent 数据目录；项目文件保存在用户选择的 Workspace 中。

本地存储方案可以在 Agent 原型完成后确定，不要过早引入多个数据库。

## 9. 桌面界面

V1 页面：

1. 概览：Agent 状态、Web 连接状态、最近操作。
2. 工作目录：选择、添加、移除授权目录。
3. 操作记录：时间、操作类型、目标路径、结果。
4. 设置：服务状态、版本、启动选项（开机启动后置）。

托盘、常驻隐藏窗口和自动更新后置。

## 10. 打包与更新

- 使用 Electron Builder 生成 Windows 安装包。
- 首先验证开发模式和打包后的文件操作一致。
- 更新机制不是 MVP 核心功能。
- 后续更新必须有版本校验、完整性校验、失败恢复和明确的用户反馈。
- 不应直接下载不可信可执行文件并静默替换。

## 11. Agent 验收标准

- 能启动和退出。
- 能选择工作目录。
- 未授权目录操作会被拒绝。
- 能在授权目录创建文件和目录。
- 路径穿越输入会被拒绝。
- 已存在文件不会被无提示覆盖。
- Web 和 Electron UI 调用同一套 Core 逻辑。
- 操作成功和失败都有可读结果及日志。
- 打包后的 Windows 程序可以在干净环境中运行。
